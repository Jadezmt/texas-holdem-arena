package com.cardarena.server.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import com.cardarena.server.game.dto.GameRequests.ActionRequest;
import com.cardarena.server.game.dto.GameRequests.ChatMessage;
import com.cardarena.server.game.dto.GameRequests.ChatRequest;
import com.cardarena.server.game.dto.GameRequests.ErrorMessage;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.TurnOptions;
import com.cardarena.server.game.model.ActionType;
import com.cardarena.server.game.model.HandResult;
import com.cardarena.server.game.model.RoomStatus;
import com.cardarena.server.game.model.Standing;
import com.cardarena.server.game.model.Street;
import com.cardarena.server.support.IntegrationTest;
import com.cardarena.server.support.StompPlayer;
import com.cardarena.server.support.StompPlayer.Inbox;
import com.cardarena.server.wallet.WalletDtos.WalletBalance;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import tools.jackson.databind.JsonNode;

/**
 * Plays a complete match the way real clients do - REST to set the table, STOMP over a real
 * WebSocket to play - against real PostgreSQL and Redis, then checks everything that should
 * have been persisted.
 */
class FullGameIT extends IntegrationTest {

  @Autowired
  private StringRedisTemplate redis;

  @Autowired
  private SimpUserRegistry userRegistry;

  @Test
  void twoPlayersPlayAMatchHeadsUpAndEveryChipIsAccountedFor() throws Exception {
    Account alice = register("alice");
    Account bob = register("bob");
    String aliceId = "u" + alice.id();
    String bobId = "u" + bob.id();

    try (StompPlayer aliceTab = StompPlayer.connect(port, alice.token());
        StompPlayer bobTab = StompPlayer.connect(port, bob.token())) {

      // --- Set the table over REST ---------------------------------------------------------
      Response created = post("/api/rooms", alice.token(),
          Map.of("name", "Friday night", "maxPlayers", 2, "totalHands", 3, "bigBlind", 10));
      assertThat(created.status()).isEqualTo(201);
      String code = created.body().get("room").get("code").asString();
      assertThat(created.body().get("room").get("smallBlind").asInt()).isEqualTo(5);
      assertThat(created.body().get("room").get("buyIn").asInt())
          .as("fifty big blinds").isEqualTo(500);
      String action = "/app/rooms/" + code + "/action";

      Inbox<RoomSnapshot> aliceRoom = aliceTab.subscribe("/topic/rooms/" + code, RoomSnapshot.class);
      Inbox<HandView> aliceHand = aliceTab.subscribe("/user/queue/hand", HandView.class);
      Inbox<ErrorMessage> aliceErrors = aliceTab.subscribe("/user/queue/errors", ErrorMessage.class);
      Inbox<ChatMessage> aliceChat =
          aliceTab.subscribe("/topic/rooms/" + code + "/chat", ChatMessage.class);
      Inbox<WalletBalance> aliceWallet =
          aliceTab.subscribe("/user/queue/wallet", WalletBalance.class);
      Inbox<HandView> bobHand = bobTab.subscribe("/user/queue/hand", HandView.class);
      Inbox<ErrorMessage> bobErrors = bobTab.subscribe("/user/queue/errors", ErrorMessage.class);
      awaitSubscriptions(aliceTab, aliceErrors, alice, 5);
      awaitSubscriptions(bobTab, bobErrors, bob, 2);

      assertThat(post("/api/rooms/" + code + "/join", bob.token(), null).status()).isEqualTo(200);
      assertThat(post("/api/rooms/" + code + "/start", bob.token(), null).status())
          .as("only the host may start").isEqualTo(403);
      JsonNode lobbyRow = get("/api/rooms", bob.token()).body().get(0);
      assertThat(lobbyRow.get("players").asInt()).isEqualTo(2);
      assertThat(lobbyRow.get("bigBlind").asInt()).isEqualTo(10);
      assertThat(lobbyRow.get("totalHands").asInt()).isEqualTo(3);
      assertThat(get("/api/rooms/current", bob.token()).body().get("room").get("code").asString())
          .isEqualTo(code);

      // Chat reaches everyone at the table.
      bobTab.send("/app/rooms/" + code + "/chat", new ChatRequest("good luck!"));
      assertThat(aliceChat.await().text()).isEqualTo("good luck!");

      Response started = post("/api/rooms/" + code + "/start", alice.token(), null);
      assertThat(started.status()).isEqualTo(200);
      assertThat(started.body().get("room").get("pot").asInt()).as("the blinds").isEqualTo(15);
      // The buy-in has left both wallets, and each player was told their new balance.
      assertThat(aliceWallet.await().balance()).isEqualTo(500);
      assertThat(balanceOf(alice.id())).isEqualTo(500);
      assertThat(balanceOf(bob.id())).isEqualTo(500);

      // --- Hand 1: Alice raises; Bob does nothing and is folded by the clock -------------------
      HandView aliceCards = aliceHand.awaitMatching(h -> h.handNumber() == 1);
      HandView bobCards = bobHand.awaitMatching(h -> h.handNumber() == 1);
      assertThat(aliceCards.cards()).hasSize(2).doesNotContainAnyElementsOf(bobCards.cards());
      assertThat(aliceCards.handRank()).as("a pair or a high card before the flop").isNotNull();
      assertThat(aliceCards.bestCards()).isSubsetOf(aliceCards.cards());
      // The REST view agrees with the pushed hand, which is what a reconnecting client
      // uses - and it never shows anyone else's cards.
      JsonNode aliceView = get("/api/rooms/" + code, alice.token()).body();
      assertThat(aliceView.get("hand").get("cards")).hasSize(2);
      assertThat(aliceView.get("room").get("players"))
          .allSatisfy(p -> assertThat(p.get("holeCards").isNull()).isTrue());

      RoomSnapshot first = aliceRoom.awaitMatching(s -> s.handNumber() == 1 && s.turn() != null);
      assertThat(first.dealerId()).isEqualTo(aliceId);
      assertThat(first.turn().playerId()).as("heads-up the button acts first").isEqualTo(aliceId);
      assertThat(first.turn().toCall()).isEqualTo(5);
      long firstTurn = first.turn().actionId();

      // Acting out of turn, answering an old turn and betting chips you do not have are all
      // refused - each with its reason, sent only to the player who tried.
      bobTab.send(action, new ActionRequest(firstTurn, ActionType.CALL, null));
      assertThat(bobErrors.await().message()).isEqualTo("It is not your turn");
      aliceTab.send(action, new ActionRequest(firstTurn - 1, ActionType.CALL, null));
      assertThat(aliceErrors.await().message()).isEqualTo("That action is out of date");
      aliceTab.send(action, new ActionRequest(firstTurn, ActionType.RAISE, 5_000));
      assertThat(aliceErrors.await().message()).contains("between 20 and 500");
      aliceTab.send(action, Map.of("actionId", firstTurn));
      assertThat(aliceErrors.await().message()).isEqualTo("Choose an action");
      aliceTab.send(action, Map.of("actionId", firstTurn, "type", "DANCE"));
      assertThat(aliceErrors.await().message()).isEqualTo("That message could not be understood");

      aliceTab.send(action, new ActionRequest(firstTurn, ActionType.RAISE, 30));
      RoomSnapshot bobToAct = aliceRoom.awaitMatching(
          s -> s.turn() != null && s.turn().playerId().equals(bobId));
      assertThat(bobToAct.turn().toCall()).isEqualTo(20);
      assertThat(bobToAct.pot()).isEqualTo(40);

      RoomSnapshot handOne = aliceRoom.awaitMatching(
          s -> s.status() == RoomStatus.SHOWDOWN && s.handNumber() == 1);
      assertZeroSum(handOne);
      assertThat(handOne.showdown().pot()).as("the uncalled part of the raise went back")
          .isEqualTo(20);
      assertThat(entryOf(handOne, bobId)).satisfies(e -> {
        assertThat(e.folded()).as("the clock folded for Bob").isTrue();
        assertThat(e.chips()).as("a timeout costs only what was already in").isEqualTo(-10);
      });
      assertThat(entryOf(handOne, aliceId)).satisfies(e -> {
        assertThat(e.winner()).isTrue();
        assertThat(e.chips()).isEqualTo(10);
        assertThat(e.shown()).as("nobody called, so nothing is shown").isFalse();
        assertThat(e.cards()).isNull();
      });
      assertThat(handOne.players()).allSatisfy(p -> assertThat(p.holeCards()).isNull());

      // --- Hand 2: seen to the flop, where Alice bets and Bob gives up -------------------------
      RoomSnapshot handTwo = aliceRoom.awaitMatching(s -> s.handNumber() == 2 && s.turn() != null);
      assertThat(handTwo.dealerId()).as("the button moved").isEqualTo(bobId);
      assertThat(handTwo.turn().playerId()).isEqualTo(bobId);
      bobTab.send(action, new ActionRequest(handTwo.turn().actionId(), ActionType.CALL, null));
      RoomSnapshot option = aliceRoom.awaitMatching(
          s -> s.turn() != null && s.turn().playerId().equals(aliceId));
      assertThat(option.turn().toCall()).as("the big blind may check").isZero();
      aliceTab.send(action, new ActionRequest(option.turn().actionId(), ActionType.CHECK, null));

      RoomSnapshot flop = aliceRoom.awaitMatching(s -> s.street() == Street.FLOP);
      assertThat(flop.board()).hasSize(3);
      assertThat(flop.turn().playerId()).as("after the flop the big blind acts first")
          .isEqualTo(aliceId);
      HandView aliceOnFlop = aliceHand.awaitMatching(
          h -> h.handNumber() == 2 && h.bestCards() != null && h.bestCards().size() == 5);
      assertThat(aliceOnFlop.bestCards()).hasSize(5).containsAll(aliceOnFlop.cards().stream()
          .filter(aliceOnFlop.bestCards()::contains).toList());
      aliceTab.send(action, new ActionRequest(flop.turn().actionId(), ActionType.RAISE, 20));
      RoomSnapshot facingBet = aliceRoom.awaitMatching(
          s -> s.turn() != null && s.turn().playerId().equals(bobId));
      assertThat(facingBet.turn().toCall()).isEqualTo(20);
      bobTab.send(action, new ActionRequest(facingBet.turn().actionId(), ActionType.FOLD, null));

      RoomSnapshot handTwoResult = aliceRoom.awaitMatching(
          s -> s.status() == RoomStatus.SHOWDOWN && s.handNumber() == 2);
      assertZeroSum(handTwoResult);
      assertThat(handTwoResult.showdown().board()).hasSize(3);
      assertThat(entryOf(handTwoResult, aliceId).chips()).isEqualTo(10);

      // --- Hand 3: Alice folds her small blind ------------------------------------------------
      RoomSnapshot handThree = aliceRoom.awaitMatching(
          s -> s.handNumber() == 3 && s.turn() != null);
      assertThat(handThree.turn().playerId()).isEqualTo(aliceId);
      aliceTab.send(action, new ActionRequest(handThree.turn().actionId(), ActionType.FOLD, null));

      // --- Final result --------------------------------------------------------------------
      RoomSnapshot finished = aliceRoom.awaitMatching(
          s -> s.status() == RoomStatus.WAITING && s.finalStandings() != null);
      assertThat(finished.finalStandings()).hasSize(2);
      Standing aliceStanding = standingOf(finished, alice);
      Standing bobStanding = standingOf(finished, bob);
      assertThat(aliceStanding.netChips()).as("+10, +10, -5").isEqualTo(15);
      assertThat(aliceStanding.placement()).isEqualTo(1);
      assertThat(bobStanding.netChips()).isEqualTo(-15);
      assertThat(bobStanding.placement()).isEqualTo(2);
      assertThat(aliceStanding.ratingBefore()).isEqualTo(1000);
      assertThat(aliceStanding.ratingAfter()).isGreaterThan(1000);
      assertThat(bobStanding.ratingAfter()).isLessThan(1000);
      assertThat(aliceErrors.queue()).isEmpty();
      assertThat(bobErrors.queue()).isEmpty();

      // --- Chips are back in the wallets, and the ledger explains every one of them --------
      assertThat(aliceWallet.await().balance()).isEqualTo(1015);
      assertThat(balanceOf(alice.id())).isEqualTo(1015);
      assertThat(balanceOf(bob.id())).isEqualTo(985);
      assertThat(ledgerOf(alice.id())).extracting(LedgerRow::type, LedgerRow::amount)
          .containsExactly(
              tuple("SIGNUP_BONUS", 1000L),
              tuple("BUY_IN", -500L),
              tuple("PAYOUT", 515L));
      assertThat(ledgerOf(alice.id()).get(1).reference())
          .as("buy-in and payout are tied together by the match key")
          .isEqualTo(ledgerOf(alice.id()).get(2).reference());
      for (Account player : List.of(alice, bob)) {
        assertThat(ledgerOf(player.id()).stream().mapToLong(LedgerRow::amount).sum())
            .as("%s: balance equals the sum of the ledger", player.username())
            .isEqualTo(balanceOf(player.id()));
      }
      JsonNode walletView = get("/api/wallet", bob.token()).body();
      assertThat(walletView.get("balance").asLong()).isEqualTo(985);
      assertThat(walletView.get("transactions").get(0).get("type").asString())
          .as("newest first").isEqualTo("PAYOUT");
      assertThat(walletView.get("transactions").get(0).get("amount").asLong()).isEqualTo(485);

      // --- What was persisted --------------------------------------------------------------
      Response history = get("/api/matches", alice.token());
      assertThat(history.body().get("totalElements").asInt()).isEqualTo(1);
      JsonNode row = history.body().get("content").get(0);
      assertThat(row.get("roomName").asString()).isEqualTo("Friday night");
      assertThat(row.get("playerCount").asInt()).isEqualTo(2);
      assertThat(row.get("variant").asString()).isEqualTo("HOLDEM");
      assertThat(row.get("hands").asInt()).isEqualTo(3);
      assertThat(row.get("bigBlind").asInt()).isEqualTo(10);
      assertThat(row.get("netChips").asInt()).isEqualTo(15);
      assertThat(row.get("placement").asInt()).isEqualTo(1);
      assertThat(row.get("ratingAfter").asInt()).isEqualTo(aliceStanding.ratingAfter());

      Response detail = get("/api/matches/" + row.get("matchId").asLong(), bob.token());
      assertThat(detail.status()).isEqualTo(200);
      assertThat(detail.body().get("variant").asString()).isEqualTo("HOLDEM");
      assertThat(detail.body().get("hands").asInt()).isEqualTo(3);
      assertThat(detail.body().get("bigBlind").asInt()).isEqualTo(10);
      assertThat(detail.body().get("participants")).hasSize(2);
      assertThat(detail.body().get("participants").findValuesAsString("netChips"))
          .containsExactly("15", "-15");
      JsonNode handLog = detail.body().get("handLog");
      assertThat(handLog).hasSize(3);
      JsonNode topOfHandOne = handLog.get(0).get("entries").get(0);
      assertThat(handLog.get(0).get("pot").asInt()).isEqualTo(20);
      assertThat(handLog.get(0).get("pots").get(0).get("winnerIds").get(0).asString())
          .isEqualTo(aliceId);
      assertThat(topOfHandOne.get("winner").asBoolean()).isTrue();
      assertThat(topOfHandOne.get("shown").asBoolean()).isFalse();
      assertThat(topOfHandOne.get("cards").isNull())
          .as("cards nobody paid to see are not stored either").isTrue();
      assertThat(handLog.get(1).get("board")).hasSize(3);
      assertThat(get("/api/matches/999999", bob.token()).status()).isEqualTo(404);

      JsonNode aliceProfile = get("/api/users/me", alice.token()).body();
      assertThat(aliceProfile.get("chips").asLong()).isEqualTo(1015);
      assertThat(aliceProfile.get("gamesPlayed").asInt()).isEqualTo(1);
      assertThat(aliceProfile.get("rating").asInt()).isEqualTo(aliceStanding.ratingAfter());
      assertThat(aliceProfile.get("gamesWon").asInt()).isEqualTo(1);
      assertThat(aliceProfile.get("rank").isNull()).isFalse();

      // Redis holds the derived index; the public leaderboard is served from it.
      assertThat(redis.opsForZSet().score(LeaderboardKeys.RATING, String.valueOf(alice.id())))
          .isEqualTo((double) aliceStanding.ratingAfter());
      assertThat(redis.opsForZSet().score(LeaderboardKeys.RATING, String.valueOf(bob.id())))
          .isEqualTo((double) bobStanding.ratingAfter());
      assertThat(get("/api/leaderboard?limit=100", null).body().findValuesAsString("username"))
          .contains(alice.username(), bob.username());
    }
  }

  @Test
  void aTableWithABotPlaysShowdownsAndAllInsWithoutLeakingACard() throws Exception {
    Account alice = register("carol");
    Account bob = register("dave");

    try (StompPlayer aliceTab = StompPlayer.connect(port, alice.token());
        StompPlayer bobTab = StompPlayer.connect(port, bob.token())) {
      String code = post("/api/rooms", alice.token(),
          Map.of("name", "With a bot", "maxPlayers", 3, "totalHands", 4, "bigBlind", 20))
          .body().get("room").get("code").asString();

      // Both people call or check every turn the moment it comes, so every hand they are in
      // goes to a showdown - or to an all-in run-out when the bot shoves.
      List<RoomSnapshot> seen = new CopyOnWriteArrayList<>();
      Inbox<ErrorMessage> aliceErrors = aliceTab.subscribe("/user/queue/errors", ErrorMessage.class);
      Inbox<ErrorMessage> bobErrors = bobTab.subscribe("/user/queue/errors", ErrorMessage.class);
      callEverything(aliceTab, code, alice, seen);
      callEverything(bobTab, code, bob, null);
      awaitSubscriptions(aliceTab, aliceErrors, alice, 2);
      awaitSubscriptions(bobTab, bobErrors, bob, 2);

      post("/api/rooms/" + code + "/join", bob.token(), null);
      assertThat(post("/api/rooms/" + code + "/bots", alice.token(), null).status()).isEqualTo(200);
      assertThat(post("/api/rooms/" + code + "/start", alice.token(), null).status())
          .isEqualTo(200);
      assertThat(balanceOf(alice.id())).as("a buy-in of fifty big blinds").isZero();

      await().atMost(Duration.ofSeconds(30)).until(() -> seen.stream()
          .anyMatch(s -> s.status() == RoomStatus.WAITING && s.finalStandings() != null));
      RoomSnapshot finished = seen.get(seen.size() - 1);

      // Nobody's cards were public while anyone could still bet.
      assertThat(seen).filteredOn(s -> s.turn() != null).isNotEmpty()
          .allSatisfy(s -> assertThat(s.players())
              .allSatisfy(p -> assertThat(p.holeCards()).isNull()));
      // Every settled hand is zero-sum, and one that was shown down has a full board.
      List<RoomSnapshot> showdowns = seen.stream()
          .filter(s -> s.status() == RoomStatus.SHOWDOWN).toList();
      assertThat(showdowns).isNotEmpty().allSatisfy(s -> {
        assertZeroSum(s);
        if (s.showdown().entries().stream().anyMatch(e -> e.shown())) {
          assertThat(s.showdown().board()).hasSize(5);
        }
        assertThat(s.showdown().entries()).filteredOn(e -> e.shown()).allSatisfy(e -> {
          assertThat(e.cards()).hasSize(2);
          assertThat(e.bestCards()).hasSize(5);
          assertThat(e.handRank()).isNotNull();
        });
        assertThat(s.showdown().pots().stream().mapToInt(p -> p.amount()).sum())
            .isEqualTo(s.showdown().pot());
      });
      // Chips never left the table: at every moment stacks and pot add up to three buy-ins.
      assertThat(seen).filteredOn(s -> s.status() == RoomStatus.PLAYING)
          .allSatisfy(s -> assertThat(
              s.players().stream().mapToInt(p -> p.stack()).sum() + s.pot()).isEqualTo(3000));

      assertThat(finished.finalStandings()).hasSize(3);
      assertThat(finished.finalStandings().stream().mapToInt(Standing::netChips).sum())
          .as("chips only move between the three seats").isZero();
      assertThat(finished.finalStandings()).filteredOn(Standing::bot)
          .singleElement().satisfies(s -> assertThat(s.ratingAfter()).isNull());
      for (Account player : List.of(alice, bob)) {
        Standing standing = standingOf(finished, player);
        assertThat(standing.ratingAfter()).isNotNull();
        assertThat(balanceOf(player.id())).isEqualTo(1000 + standing.netChips());
        assertThat(ledgerOf(player.id())).extracting(LedgerRow::type, LedgerRow::amount)
            .containsExactly(
                tuple("SIGNUP_BONUS", 1000L),
                tuple("BUY_IN", -1000L),
                tuple("PAYOUT", 1000L + standing.netChips()));
      }
      assertThat(aliceErrors.queue()).isEmpty();
      assertThat(bobErrors.queue()).isEmpty();

      int handsPlayed = showdowns.stream().mapToInt(RoomSnapshot::handNumber).max().orElseThrow();
      JsonNode row = get("/api/matches", alice.token()).body().get("content").get(0);
      assertThat(row.get("hands").asInt()).isEqualTo(handsPlayed);
      assertThat(row.get("bigBlind").asInt()).isEqualTo(20);
      assertThat(get("/api/matches/" + row.get("matchId").asLong(), alice.token())
          .body().get("handLog")).hasSize(handsPlayed);
    }
  }

  @Test
  void aSeatIsFreedWhenAPlayerDisconnectsFromAWaitingRoomAndDoesNotReturn() throws Exception {
    Account host = register("host");
    Account guest = register("guest");
    String code;
    try (StompPlayer hostTab = StompPlayer.connect(port, host.token())) {
      Inbox<ErrorMessage> hostErrors = hostTab.subscribe("/user/queue/errors", ErrorMessage.class);
      awaitSubscriptions(hostTab, hostErrors, host, 1);
      code = post("/api/rooms", host.token(),
          Map.of("name", "Drop test", "maxPlayers", 2, "totalHands", 3, "bigBlind", 10))
          .body().get("room").get("code").asString();

      try (StompPlayer guestTab = StompPlayer.connect(port, guest.token())) {
        Inbox<ErrorMessage> guestErrors =
            guestTab.subscribe("/user/queue/errors", ErrorMessage.class);
        awaitSubscriptions(guestTab, guestErrors, guest, 1);
        post("/api/rooms/" + code + "/join", guest.token(), null);
        assertThat(get("/api/rooms/" + code, host.token()).body().get("room").get("players"))
            .hasSize(2);
      }

      // The guest's only tab is gone; after the grace period the seat opens up again.
      String roomPath = "/api/rooms/" + code;
      await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
          assertThat(get(roomPath, host.token()).body().get("room").get("players")).hasSize(1));
      assertThat(get("/api/rooms/current", guest.token()).status()).isEqualTo(204);
    }
    // Then the host leaves too, and the empty room closes.
    String roomPath = "/api/rooms/" + code;
    await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
        assertThat(get(roomPath, host.token()).status()).isEqualTo(404));
  }

  @Test
  void aMatchIsRefusedWhenAPlayerCannotCoverTheBuyInAndNoChipsMove() {
    Account host = register("broke");
    // Blinds of 50/100 cost 5,000 chips to sit down; a new player has 1,000.
    String code = post("/api/rooms", host.token(),
        Map.of("name", "High rollers", "maxPlayers", 2, "totalHands", 5, "bigBlind", 100))
        .body().get("room").get("code").asString();
    post("/api/rooms/" + code + "/bots", host.token(), null);

    Response start = post("/api/rooms/" + code + "/start", host.token(), null);

    assertThat(start.status()).isEqualTo(409);
    assertThat(start.body().get("detail").asString())
        .isEqualTo(host.username() + " needs 5000 chips to buy in but has 1000");
    assertThat(balanceOf(host.id())).isEqualTo(1000);
    assertThat(ledgerOf(host.id())).extracting(LedgerRow::type).containsExactly("SIGNUP_BONUS");
    assertThat(get("/api/rooms/" + code, host.token()).body().get("room").get("status").asString())
        .isEqualTo("WAITING");
    post("/api/rooms/" + code + "/leave", host.token(), null);
  }

  @Test
  void aTableWithImpossibleStakesIsRejected() {
    Account host = register("picky");
    assertThat(post("/api/rooms", host.token(),
        Map.of("name", "Odd", "maxPlayers", 2, "totalHands", 5, "bigBlind", 15)).status())
        .as("an odd big blind has no whole small blind").isEqualTo(400);
    assertThat(post("/api/rooms", host.token(),
        Map.of("name", "Tiny", "maxPlayers", 2, "totalHands", 5, "bigBlind", 0)).status())
        .isEqualTo(400);
    assertThat(post("/api/rooms", host.token(),
        Map.of("name", "Huge", "maxPlayers", 2, "totalHands", 5, "bigBlind", 202)).status())
        .isEqualTo(400);
    assertThat(post("/api/rooms", host.token(),
        Map.of("name", "Short", "maxPlayers", 2, "totalHands", 2, "bigBlind", 10)).status())
        .as("a match is at least three hands").isEqualTo(400);
    assertThat(post("/api/rooms", host.token(),
        Map.of("name", "Crowded", "maxPlayers", 7, "totalHands", 5, "bigBlind", 10)).status())
        .isEqualTo(400);
    assertThat(get("/api/rooms/current", host.token()).status()).isEqualTo(204);
  }

  @Test
  void aSocketWithoutAValidTokenIsRefused() {
    assertThatThrownBy(() -> StompPlayer.connect(port, "not.a.token"))
        .isInstanceOf(ExecutionException.class);
    assertThatThrownBy(() -> StompPlayer.connect(port, null))
        .isInstanceOf(ExecutionException.class);
  }

  /**
   * Blocks until the server has registered this session's subscriptions, so the test never
   * races a broadcast. Inbound frames are handled concurrently, so this waits for two things:
   * the user registry to list every subscription, and a command sent afterwards to be
   * answered on the session's own error queue.
   */
  private void awaitSubscriptions(StompPlayer tab, Inbox<ErrorMessage> errors, Account account,
      int subscriptions) throws InterruptedException {
    await().atMost(Duration.ofSeconds(5)).until(() -> {
      SimpUser user = userRegistry.getUser(String.valueOf(account.id()));
      return user != null && user.getSessions().stream()
          .mapToInt(session -> session.getSubscriptions().size()).sum() == subscriptions;
    });
    tab.send("/app/rooms/NOROOM/chat", new ChatRequest("ping"));
    assertThat(errors.await().message()).contains("Room not found");
  }

  /**
   * Subscribes a player to the room and answers every turn of theirs with a call (which the
   * server treats as a check when there is nothing to call).
   *
   * @param seen if given, collects every snapshot this player receives
   */
  private static void callEverything(StompPlayer tab, String code, Account account,
      List<RoomSnapshot> seen) {
    String me = "u" + account.id();
    Set<Long> answered = ConcurrentHashMap.newKeySet();
    tab.subscribe("/topic/rooms/" + code, RoomSnapshot.class, snapshot -> {
      if (seen != null) {
        seen.add(snapshot);
      }
      TurnOptions turn = snapshot.turn();
      if (turn != null && turn.playerId().equals(me) && answered.add(turn.actionId())) {
        tab.send("/app/rooms/" + code + "/action",
            new ActionRequest(turn.actionId(), ActionType.CALL, null));
      }
    });
  }

  private static void assertZeroSum(RoomSnapshot showdown) {
    assertThat(showdown.showdown().entries().stream().mapToInt(e -> e.chips()).sum())
        .as("hand %d: chips won equal chips lost", showdown.handNumber()).isZero();
  }

  private static HandResult.Entry entryOf(RoomSnapshot showdown, String playerId) {
    return showdown.showdown().entries().stream()
        .filter(e -> e.playerId().equals(playerId)).findFirst().orElseThrow();
  }

  private static Standing standingOf(RoomSnapshot snapshot, Account account) {
    return snapshot.finalStandings().stream()
        .filter(s -> account.id() == (s.userId() == null ? -1 : s.userId()))
        .findFirst().orElseThrow();
  }
}
