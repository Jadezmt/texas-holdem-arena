package com.cardarena.server.load;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.cardarena.server.game.dto.GameRequests.ActionRequest;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.TurnOptions;
import com.cardarena.server.game.model.ActionType;
import com.cardarena.server.game.model.RoomStatus;
import com.cardarena.server.match.MatchRepository;
import com.cardarena.server.support.IntegrationTest;
import com.cardarena.server.support.StompPlayer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.context.TestPropertySource;

/**
 * Load simulation: many rooms play full Hold'em matches at the same time, each with two
 * players on real WebSocket connections plus one bot, against real PostgreSQL and Redis.
 *
 * <p>It checks that nothing is lost under concurrency - every match finishes and is stored
 * exactly once, every buy-in is paid out exactly once, and every wallet still equals the sum
 * of its ledger - and measures the round trip of the game's hottest path: a player sends
 * their action and receives the snapshot in which the table has moved on.
 *
 * <p>Run with {@code ./gradlew :server:loadTest} (add {@code -Prooms=300} to scale). Client
 * and server share one JVM and machine, so the numbers describe the server's own overhead,
 * not a network.
 */
@Tag("load")
@TestPropertySource(properties = {
    "game.turn-timeout=30s",
    "game.showdown-duration=250ms",
    "game.uncontested-duration=150ms",
    "game.max-rooms=5000",
    "spring.datasource.hikari.maximum-pool-size=20"
})
class LoadSimulationIT extends IntegrationTest {

  private static final int HANDS = 3;
  private static final int BIG_BLIND = 10;
  private static final int BUY_IN = 50 * BIG_BLIND;
  /** Players mostly check or call, so most hands are played to a showdown. */
  private static final int RAISE_PERCENT = 10;
  private static final int FOLD_PERCENT = 5;

  @Autowired
  private MatchRepository matches;

  @Autowired
  private SimpUserRegistry userRegistry;

  private final ConcurrentLinkedQueue<Long> actionLatenciesNanos = new ConcurrentLinkedQueue<>();
  private final AtomicLong messagesReceived = new AtomicLong();
  private final AtomicLong actionsSent = new AtomicLong();
  private final AtomicLong handsSettled = new AtomicLong();

  @Test
  void manyRoomsPlayFullMatchesConcurrently() throws Exception {
    int rooms = Integer.getInteger("load.rooms", 100);
    long matchesBefore = matches.count();

    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      // Accounts are created up front so that password hashing is not part of the measurement.
      List<Future<Account[]>> accounts = new ArrayList<>();
      for (int i = 0; i < rooms; i++) {
        accounts.add(executor.submit(() -> new Account[] {register("lh"), register("lg")}));
      }
      List<Account[]> pairs = new ArrayList<>();
      List<Long> playerIds = new ArrayList<>();
      for (Future<Account[]> future : accounts) {
        Account[] pair = future.get(120, TimeUnit.SECONDS);
        pairs.add(pair);
        playerIds.add(pair[0].id());
        playerIds.add(pair[1].id());
      }

      long started = System.nanoTime();
      List<Future<?>> tables = new ArrayList<>();
      for (Account[] pair : pairs) {
        tables.add(executor.submit(() -> {
          playMatch(pair[0], pair[1]);
          return null;
        }));
      }
      for (Future<?> table : tables) {
        table.get(120, TimeUnit.SECONDS);
      }
      double seconds = (System.nanoTime() - started) / 1e9;

      long recorded = matches.count() - matchesBefore;
      long[] sorted = actionLatenciesNanos.stream().mapToLong(Long::longValue).sorted().toArray();
      String summary = String.format(
          "%n=== Load simulation ===%n"
              + "rooms: %d   websocket clients: %d   hands per match: up to %d%n"
              + "matches recorded: %d   hands settled: %d   wall time: %.2fs   matches/s: %.1f%n"
              + "messages received by clients: %d (%.0f/s)%n"
              + "action -> snapshot round trip (n=%d): p50 %.1fms   p95 %.1fms   p99 %.1fms   max %.1fms%n",
          rooms, rooms * 2, HANDS, recorded, handsSettled.get(), seconds, recorded / seconds,
          messagesReceived.get(), messagesReceived.get() / seconds, sorted.length,
          percentileMs(sorted, 50), percentileMs(sorted, 95), percentileMs(sorted, 99),
          sorted.length == 0 ? 0 : sorted[sorted.length - 1] / 1e6);
      System.out.println(summary);
      Path report = Path.of("build", "reports", "load", "summary.txt");
      Files.createDirectories(report.getParent());
      Files.writeString(report, summary);

      assertThat(recorded).as("every match is stored exactly once").isEqualTo(rooms);
      assertThat((long) sorted.length).as("every action by every player is answered")
          .isEqualTo(actionsSent.get());
      assertThat(sorted.length).as("players acted at least once a hand")
          .isGreaterThanOrEqualTo(rooms);
      assertThat(percentileMs(sorted, 99)).as("p99 action round trip in ms").isLessThan(2000);
      assertChipsAreConserved(playerIds, rooms);
    }
  }

  private void playMatch(Account host, Account guest) throws Exception {
    try (StompPlayer hostTab = StompPlayer.connect(port, host.token());
        StompPlayer guestTab = StompPlayer.connect(port, guest.token())) {
      String code = post("/api/rooms", host.token(),
          Map.of("name", "Load " + host.id(), "maxPlayers", 3, "totalHands", HANDS,
              "bigBlind", BIG_BLIND))
          .body().get("room").get("code").asString();
      CountDownLatch finished = new CountDownLatch(1);

      actOnEveryTurn(hostTab, code, host, finished);
      actOnEveryTurn(guestTab, code, guest, null);
      hostTab.subscribe("/user/queue/hand", HandView.class,
          hand -> messagesReceived.incrementAndGet());
      guestTab.subscribe("/user/queue/hand", HandView.class,
          hand -> messagesReceived.incrementAndGet());
      awaitSubscriptions(host, 2);
      awaitSubscriptions(guest, 2);

      assertThat(post("/api/rooms/" + code + "/join", guest.token(), null).status())
          .isEqualTo(200);
      assertThat(post("/api/rooms/" + code + "/bots", host.token(), null).status())
          .isEqualTo(200);
      assertThat(post("/api/rooms/" + code + "/start", host.token(), null).status())
          .isEqualTo(200);

      assertThat(finished.await(60, TimeUnit.SECONDS)).as("match in room %s finished", code)
          .isTrue();
      post("/api/rooms/" + code + "/leave", guest.token(), null);
      post("/api/rooms/" + code + "/leave", host.token(), null);
    }
  }

  /**
   * Plays one seat: acts the moment a snapshot says it is this player's turn - usually a
   * check or call, now and then a raise or a fold - and times how long the server takes to
   * answer with a snapshot in which that turn is over.
   *
   * @param finished if given, released when the match's final standings arrive
   */
  private void actOnEveryTurn(StompPlayer tab, String code, Account account,
      CountDownLatch finished) {
    String me = "u" + account.id();
    String destination = "/app/rooms/" + code + "/action";
    AtomicLong pendingActionId = new AtomicLong(-1);
    AtomicLong sentAt = new AtomicLong();
    AtomicLong lastShowdown = new AtomicLong();
    tab.subscribe("/topic/rooms/" + code, RoomSnapshot.class, snapshot -> {
      messagesReceived.incrementAndGet();
      TurnOptions turn = snapshot.turn();
      long pending = pendingActionId.get();
      if (pending >= 0 && (turn == null || turn.actionId() != pending)) {
        actionLatenciesNanos.add(System.nanoTime() - sentAt.get());
        pendingActionId.set(-1);
      }
      if (turn != null && turn.playerId().equals(me) && turn.actionId() != pending) {
        pendingActionId.set(turn.actionId());
        sentAt.set(System.nanoTime());
        actionsSent.incrementAndGet();
        tab.send(destination, choose(turn));
      }
      if (finished != null) {
        if (snapshot.status() == RoomStatus.SHOWDOWN
            && lastShowdown.getAndSet(snapshot.handNumber()) != snapshot.handNumber()) {
          handsSettled.incrementAndGet();
        } else if (snapshot.status() == RoomStatus.WAITING
            && snapshot.finalStandings() != null) {
          finished.countDown();
        }
      }
    });
  }

  private static ActionRequest choose(TurnOptions turn) {
    int roll = ThreadLocalRandom.current().nextInt(100);
    if (roll < RAISE_PERCENT && turn.canRaise()) {
      return new ActionRequest(turn.actionId(), ActionType.RAISE, turn.minRaiseTo());
    }
    if (roll >= 100 - FOLD_PERCENT && turn.toCall() > 0) {
      return new ActionRequest(turn.actionId(), ActionType.FOLD, null);
    }
    return new ActionRequest(turn.actionId(), ActionType.CALL, null);
  }

  /**
   * The money check: after hundreds of concurrent matches, every simulated player bought in
   * exactly once and was paid out exactly once, no payout exceeded what a table could hold,
   * and every wallet equals the sum of its ledger.
   */
  private void assertChipsAreConserved(List<Long> playerIds, int rooms) {
    long buyIn = BUY_IN;
    long totalNet = 0;
    for (long playerId : playerIds) {
      List<LedgerRow> ledger = ledgerOf(playerId);
      assertThat(ledger).extracting(LedgerRow::type)
          .as("ledger of player %d", playerId)
          .containsExactly("SIGNUP_BONUS", "BUY_IN", "PAYOUT");
      LedgerRow in = ledger.get(1);
      LedgerRow out = ledger.get(2);
      assertThat(in.amount()).isEqualTo(-buyIn);
      assertThat(out.reference()).as("paid out for the match that was bought into")
          .isEqualTo(in.reference());
      assertThat(out.amount()).isBetween(0L, 3 * buyIn);
      assertThat(out.memo()).as("settled by the match, not by crash recovery").isNull();
      assertThat(ledger.stream().mapToLong(LedgerRow::amount).sum())
          .as("balance of player %d equals the sum of their ledger", playerId)
          .isEqualTo(balanceOf(playerId));
      totalNet += out.amount() + in.amount();
    }
    long orphans = jdbc.sql("""
            select count(*) from chip_transactions b
            where b.type = 'BUY_IN'
              and (select count(*) from chip_transactions p
                   where p.user_id = b.user_id and p.type = 'PAYOUT'
                     and p.reference = b.reference) <> 1
            """).query(Long.class).single();
    assertThat(orphans).as("buy-ins without exactly one payout").isZero();
    // Humans only trade chips with each other and with one bot per table, whose stake is
    // bounded by the same buy-in.
    assertThat(Math.abs(totalNet)).isLessThanOrEqualTo(rooms * 2 * buyIn);
  }

  private void awaitSubscriptions(Account account, int subscriptions) {
    await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(10)).until(() -> {
      SimpUser user = userRegistry.getUser(String.valueOf(account.id()));
      return user != null && user.getSessions().stream()
          .mapToInt(session -> session.getSubscriptions().size()).sum() == subscriptions;
    });
  }

  private static double percentileMs(long[] sorted, int percentile) {
    if (sorted.length == 0) {
      return 0;
    }
    int index = (int) Math.ceil(percentile / 100.0 * sorted.length) - 1;
    return sorted[Math.max(0, Math.min(sorted.length - 1, index))] / 1e6;
  }
}
