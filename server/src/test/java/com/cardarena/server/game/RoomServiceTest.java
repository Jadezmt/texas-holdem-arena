package com.cardarena.server.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.ApiException;
import com.cardarena.server.config.GameProperties;
import com.cardarena.server.game.dto.GameRequests.CreateRoomRequest;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.RoomView;
import com.cardarena.server.game.dto.TurnOptions;
import com.cardarena.server.game.model.ActionType;
import com.cardarena.server.game.model.GameRuleException;
import com.cardarena.server.game.model.HandResult;
import com.cardarena.server.game.model.MatchOutcome;
import com.cardarena.server.game.model.RatingChange;
import com.cardarena.server.game.model.RoomStatus;
import com.cardarena.server.game.model.Street;
import com.cardarena.server.leaderboard.LeaderboardService;
import com.cardarena.server.match.MatchService;
import com.cardarena.server.match.MatchService.MatchRecord;
import com.cardarena.server.support.RecordingPublisher;
import com.cardarena.server.user.User;
import com.cardarena.server.user.UserRepository;
import com.cardarena.server.wallet.InsufficientChipsException;
import com.cardarena.server.wallet.WalletService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * The room service with real timers and threads but no network or database: collaborators
 * are mocked and published events are recorded.
 */
class RoomServiceTest {

  private static final AuthUser ALICE = new AuthUser(1, "alice");
  private static final AuthUser BOB = new AuthUser(2, "bob");
  private static final Duration PATIENCE = Duration.ofSeconds(5);
  private static final int BIG_BLIND = 10;

  private final RecordingPublisher events = new RecordingPublisher();
  private final MatchService matches = mock(MatchService.class);
  private final WalletService wallet = mock(WalletService.class);
  private final LeaderboardService leaderboard = mock(LeaderboardService.class);
  private final UserRepository users = mock(UserRepository.class);
  private final PresenceTracker presence = new PresenceTracker();
  private ThreadPoolTaskScheduler scheduler;

  @BeforeEach
  void setUp() {
    scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(4);
    scheduler.initialize();
    for (AuthUser user : List.of(ALICE, BOB)) {
      User account = mock(User.class);
      when(account.getId()).thenReturn(user.id());
      when(account.getUsername()).thenReturn(user.username());
      when(account.getRating()).thenReturn(1000);
      when(users.findById(user.id())).thenReturn(Optional.of(account));
      presence.sessionOpened(user.id(), "session-" + user.id());
    }
  }

  @AfterEach
  void tearDown() {
    scheduler.shutdown();
  }

  /** @param turnTimeout how long a seat has to act before the server acts for it */
  private RoomService service(Duration turnTimeout) {
    return service(turnTimeout, Duration.ofMillis(60));
  }

  /** @param handPause how long a settled hand stays up before the next deal */
  private RoomService service(Duration turnTimeout, Duration handPause) {
    GameProperties properties = new GameProperties(turnTimeout, handPause,
        handPause, Duration.ofMillis(20), Duration.ofMillis(10),
        Duration.ofMillis(40), Duration.ofMillis(150), Duration.ofHours(1), 2);
    return new RoomService(properties, events, scheduler, matches, wallet, leaderboard, users,
        presence, Clock.systemUTC(), new SimpleMeterRegistry());
  }

  /** A table with blinds of 5/10, so a buy-in and starting stack of 500. */
  private static CreateRoomRequest table(int seats, int hands) {
    return new CreateRoomRequest("Test table", seats, hands, BIG_BLIND);
  }

  private TurnOptions turn() {
    return events.last().turn();
  }

  /** Acts for whoever's turn it is, as that user. */
  private void act(RoomService service, String code, AuthUser user, ActionType type,
      Integer amount) {
    service.act(code, user, turn().actionId(), type, amount);
  }

  /**
   * The first snapshot published that matches. Tests look results up this way rather than
   * taking the latest snapshot, because timers keep the table moving behind their back.
   */
  private RoomSnapshot first(Predicate<RoomSnapshot> condition) {
    return events.snapshots.stream().filter(condition).findFirst().orElseThrow();
  }

  private static PlayerView player(RoomSnapshot snapshot, String playerId) {
    return snapshot.players().stream()
        .filter(p -> p.playerId().equals(playerId)).findFirst().orElseThrow();
  }

  // --- Seating ---------------------------------------------------------------------------

  @Test
  void aUserHoldsOnlyOneSeatAtATime() {
    RoomService service = service(Duration.ofSeconds(30));
    String first = service.create(ALICE, table(2, 3)).room().code();
    String second = service.create(BOB, table(2, 3)).room().code();

    assertThatThrownBy(() -> service.create(ALICE, table(2, 3)))
        .isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    assertThatThrownBy(() -> service.join(second, ALICE))
        .isInstanceOf(ApiException.class).hasMessageContaining(first);
    // Re-joining your own room is harmless.
    assertThat(service.join(first, ALICE).room().players()).hasSize(1);
  }

  @Test
  void theServerRefusesNewRoomsBeyondItsLimit() {
    RoomService service = service(Duration.ofSeconds(30));
    service.create(ALICE, table(2, 3));
    service.create(BOB, table(2, 3));
    AuthUser carol = new AuthUser(3, "carol");
    when(users.findById(3L)).thenReturn(Optional.of(mock(User.class)));

    assertThatThrownBy(() -> service.create(carol, table(2, 3)))
        .isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
  }

  @Test
  void onlyTheHostControlsTheTable() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(3, 3)).room().code();
    service.join(code, BOB);

    assertThatThrownBy(() -> service.start(code, BOB))
        .isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> service.addBot(code, BOB)).isInstanceOf(ApiException.class);
    assertThat(service.addBot(code, ALICE).room().players()).hasSize(3);
    verify(wallet, never()).buyIn(anyString(), any(), anyLong());
  }

  @Test
  void aRoomClosesWhenTheLastPersonLeavesAndFreesTheirSeat() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(3, 3)).room().code();
    service.addBot(code, ALICE);

    service.leave(code, ALICE);

    assertThat(events.last().closed()).isTrue();
    assertThat(service.listRooms()).isEmpty();
    assertThat(events.lobby).isEmpty();
    assertThatThrownBy(() -> service.view(code, ALICE)).isInstanceOf(ApiException.class);
    assertThat(service.create(ALICE, table(2, 3)).room().code()).isNotEqualTo(code);
    verify(wallet, never()).payout(anyString(), any());
  }

  // --- Buying in -------------------------------------------------------------------------

  @Test
  void startingAMatchTakesEveryHumansBuyInAndDealsTheFirstHand() {
    when(wallet.buyIn(anyString(), any(), anyLong())).thenReturn(Map.of(1L, 500L, 2L, 500L));
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(3, 3)).room().code();
    service.join(code, BOB);
    service.addBot(code, ALICE);

    RoomView view = service.start(code, ALICE);
    RoomSnapshot started = view.room();

    // Fifty big blinds each; the bot has no wallet.
    verify(wallet).buyIn(anyString(), eq(List.of(1L, 2L)), eq(500L));
    assertThat(started.buyIn()).isEqualTo(500);
    assertThat(started.status()).isEqualTo(RoomStatus.PLAYING);
    assertThat(started.handNumber()).isEqualTo(1);
    assertThat(started.street()).isEqualTo(Street.PREFLOP);
    assertThat(started.pot()).as("the blinds").isEqualTo(15);
    assertThat(started.turn().playerId()).as("three-handed the button acts first").isEqualTo("u1");
    assertThat(started.deadlineEpochMs()).isGreaterThan(started.serverTimeEpochMs());
    assertThat(started.players()).allSatisfy(p -> assertThat(p.holeCards()).isNull());
    assertThat(view.hand().cards()).hasSize(2);
    assertThat(events.lastHandByUser.get(1L).cards()).isEqualTo(view.hand().cards());
    assertThat(events.lastHandByUser.get(2L).cards()).hasSize(2)
        .doesNotContainAnyElementsOf(view.hand().cards());
    assertThat(events.lastBalanceByUser).containsEntry(1L, 500L).containsEntry(2L, 500L);
  }

  @Test
  void aMatchDoesNotStartIfAnyPlayerCannotAffordTheBuyIn() {
    when(wallet.buyIn(anyString(), any(), anyLong()))
        .thenThrow(new InsufficientChipsException(2, 500, 40));
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);
    int published = events.snapshots.size();

    assertThatThrownBy(() -> service.start(code, ALICE))
        .isInstanceOfSatisfying(ApiException.class, e -> {
          assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
          assertThat(e.getMessage()).isEqualTo("bob needs 500 chips to buy in but has 40");
        });

    assertThat(service.view(code, ALICE).room().status()).isEqualTo(RoomStatus.WAITING);
    assertThat(events.snapshots).as("nothing changed, so nothing was published")
        .hasSize(published);
    assertThat(events.lastHandByUser).isEmpty();
  }

  @Test
  void aMatchThatCannotStartForAnyOtherReasonNeverTouchesAWallet() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();

    assertThatThrownBy(() -> service.start(code, ALICE))
        .isInstanceOf(GameRuleException.class).hasMessageContaining("two players");

    verify(wallet, never()).buyIn(anyString(), any(), anyLong());
  }

  // --- Hand flow -------------------------------------------------------------------------

  @Test
  void theTurnPassesAsSoonAsAPlayerActsAndEachStreetRefreshesPrivateHands() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);
    assertThat(turn().playerId()).as("heads-up the button acts first").isEqualTo("u1");
    assertThat(events.lastHandByUser.get(1L).handRank()).as("named from the deal").isNotNull();

    act(service, code, ALICE, ActionType.CALL, null);
    assertThat(turn().playerId()).isEqualTo("u2");
    assertThat(turn().toCall()).isZero();
    assertThat(player(events.last(), "u1").lastAction().type()).isEqualTo(ActionType.CALL);

    act(service, code, BOB, ActionType.CHECK, null);
    RoomSnapshot flop = events.last();
    assertThat(flop.street()).isEqualTo(Street.FLOP);
    assertThat(flop.board()).hasSize(3);
    assertThat(flop.pot()).isEqualTo(20);
    assertThat(flop.turn().playerId()).isEqualTo("u2");
    assertThat(events.lastHandByUser.get(1L).handRank()).isNotNull();
    assertThat(events.lastHandByUser.get(1L).bestCards()).hasSize(5);
    assertThat(events.lastHandByUser.get(2L).handRank()).isNotNull();

    act(service, code, BOB, ActionType.RAISE, 30);
    act(service, code, ALICE, ActionType.FOLD, null);
    RoomSnapshot settled = first(s -> s.status() == RoomStatus.SHOWDOWN);
    assertThat(settled.showdown().pot()).isEqualTo(20);
    assertThat(player(settled, "u2").stack()).isEqualTo(510);
    assertThat(player(settled, "u1").stack()).isEqualTo(490);
    assertThat(settled.players()).allSatisfy(p -> assertThat(p.holeCards()).isNull());
  }

  @Test
  void aSeatThatRunsOutOfTimeIsFoldedAndTheNextHandIsDealt() {
    RoomService service = service(Duration.ofMillis(150));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);

    await().atMost(PATIENCE).untilAsserted(() -> assertThat(events.snapshots)
        .anySatisfy(s -> {
          assertThat(s.status()).isEqualTo(RoomStatus.SHOWDOWN);
          assertThat(s.handNumber()).isEqualTo(1);
          assertThat(player(s, "u1").folded()).isTrue();
          assertThat(s.showdown().entries()).filteredOn(e -> e.playerId().equals("u1"))
              .singleElement().satisfies(e ->
                  assertThat(e.chips()).as("a timeout costs only the blind").isEqualTo(-5));
        })
        .anySatisfy(s -> {
          assertThat(s.status()).isEqualTo(RoomStatus.PLAYING);
          assertThat(s.handNumber()).isEqualTo(2);
          assertThat(s.dealerId()).as("the button moved").isEqualTo("u2");
        }));
  }

  @Test
  void anActionOutsideTheRulesIsRejectedAndChangesNothing() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);
    int published = events.snapshots.size();
    long actionId = turn().actionId();

    assertThatThrownBy(() -> service.act(code, BOB, actionId, ActionType.CALL, null))
        .isInstanceOf(GameRuleException.class).hasMessageContaining("not your turn");
    assertThatThrownBy(() -> service.act(code, ALICE, actionId - 1, ActionType.CALL, null))
        .isInstanceOf(GameRuleException.class).hasMessageContaining("out of date");
    assertThatThrownBy(() -> service.act(code, ALICE, actionId, ActionType.CHECK, null))
        .isInstanceOf(GameRuleException.class);
    assertThatThrownBy(() -> service.act(code, ALICE, actionId, ActionType.RAISE, 5_000))
        .isInstanceOf(GameRuleException.class);
    assertThatThrownBy(
        () -> service.act(code, new AuthUser(9, "mallory"), actionId, ActionType.FOLD, null))
        .isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

    assertThat(events.snapshots).hasSize(published);
  }

  @Test
  void whenEveryoneIsAllInTheHandsAreShownAndTheBoardIsDealtOutOnATimer() {
    when(matches.record(any())).thenReturn(new MatchRecord(Map.of(), Map.of()));
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);

    act(service, code, ALICE, ActionType.RAISE, turn().maxRaiseTo());
    act(service, code, BOB, ActionType.CALL, null);

    RoomSnapshot allIn = first(s -> s.status() == RoomStatus.PLAYING && s.turn() == null);
    assertThat(allIn.board()).isEmpty();
    assertThat(allIn.pot()).isEqualTo(1000);
    assertThat(allIn.players()).allSatisfy(p -> {
      assertThat(p.allIn()).isTrue();
      assertThat(p.holeCards()).hasSize(2);
    });
    assertThat(allIn.deadlineEpochMs()).isNotNull();

    await().atMost(PATIENCE).untilAsserted(() -> assertThat(events.snapshots)
        .anySatisfy(s -> assertThat(s.status()).isEqualTo(RoomStatus.SHOWDOWN)));
    assertThat(events.snapshots).filteredOn(s -> s.handNumber() == 1)
        .extracting(s -> s.board().size()).containsSubsequence(0, 3, 4, 5);
    RoomSnapshot showdown = events.snapshots.stream()
        .filter(s -> s.status() == RoomStatus.SHOWDOWN).findFirst().orElseThrow();
    assertThat(showdown.showdown().board()).hasSize(5);
    assertThat(showdown.showdown().entries()).allSatisfy(e -> assertThat(e.shown()).isTrue());
  }

  @Test
  void aMatchAgainstBotsRunsEveryHandThenRecordsAndPaysOutOnce() {
    when(wallet.buyIn(anyString(), any(), anyLong())).thenReturn(Map.of(1L, 500L));
    when(matches.record(any())).thenReturn(new MatchRecord(
        Map.of(1L, new RatingChange(1000, 1012)), Map.of(1L, 1040L)));
    // Alice never acts: her clock runs out every turn, while the bots play on their own.
    RoomService service = service(Duration.ofMillis(60));
    String code = service.create(ALICE, table(3, 3)).room().code();
    service.addBot(code, ALICE);
    service.addBot(code, ALICE);
    service.start(code, ALICE);

    await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
      assertThat(events.last().status()).isEqualTo(RoomStatus.WAITING);
      assertThat(events.last().finalStandings()).isNotNull();
    });

    ArgumentCaptor<String> matchKey = ArgumentCaptor.forClass(String.class);
    verify(wallet).buyIn(matchKey.capture(), eq(List.of(1L)), eq(500L));
    ArgumentCaptor<MatchOutcome> outcome = ArgumentCaptor.forClass(MatchOutcome.class);
    verify(matches, times(1)).record(outcome.capture());
    assertThat(outcome.getValue().matchKey())
        .as("the payout is recorded under the key the buy-in used")
        .isEqualTo(matchKey.getValue());
    assertThat(outcome.getValue().hands()).isEqualTo(3);
    assertThat(outcome.getValue().handLog()).extracting(HandResult::handNumber)
        .containsExactly(1, 2, 3);
    assertThat(outcome.getValue().handLog()).allSatisfy(hand ->
        assertThat(hand.entries().stream().mapToInt(HandResult.Entry::chips).sum()).isZero());
    assertThat(outcome.getValue().standings()).hasSize(3);
    assertThat(outcome.getValue().standings().stream().mapToInt(s -> s.netChips()).sum())
        .as("a match is zero-sum").isZero();
    assertThat(outcome.getValue().buyIn()).isEqualTo(500);
    assertThat(outcome.getValue().payouts().keySet()).containsExactly(1L);
    // Recording already paid the chips back; they must not be paid a second time.
    verify(wallet, never()).payout(anyString(), any());
    verify(leaderboard).updateRatings(Map.of(1L, 1012));
    assertThat(events.lastBalanceByUser).containsEntry(1L, 1040L);

    RoomSnapshot result = events.last();
    assertThat(result.pot()).isZero();
    assertThat(result.turn()).isNull();
    assertThat(result.deadlineEpochMs()).isNull();
    assertThat(result.finalStandings())
        .filteredOn(s -> s.playerId().equals("u1"))
        .singleElement()
        .satisfies(s -> {
          assertThat(s.ratingBefore()).isEqualTo(1000);
          assertThat(s.ratingAfter()).isEqualTo(1012);
        });
    assertThat(player(result, "u1").rating()).isEqualTo(1012);
    // Snapshots are strictly ordered, so clients can discard anything stale.
    assertThat(events.snapshots).extracting(RoomSnapshot::version).isSorted().doesNotHaveDuplicates();
    // Nobody's cards were ever public while there was still betting to do.
    assertThat(events.snapshots).filteredOn(s -> s.turn() != null)
        .allSatisfy(s -> assertThat(s.players()).allSatisfy(
            p -> assertThat(p.holeCards()).isNull()));
    // The table is ready for another match, which is bought into afresh.
    assertThat(service.start(code, ALICE).room().status()).isEqualTo(RoomStatus.PLAYING);
    verify(wallet, times(2)).buyIn(anyString(), any(), anyLong());
  }

  @Test
  void chipsAreStillReturnedWhenTheMatchCannotBeStored() {
    when(matches.record(any())).thenThrow(new IllegalStateException("database is down"));
    when(wallet.payout(anyString(), any())).thenReturn(Map.of(1L, 1000L));
    RoomService service = service(Duration.ofMillis(60));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.addBot(code, ALICE);
    service.start(code, ALICE);

    await().atMost(Duration.ofSeconds(20)).untilAsserted(
        () -> assertThat(events.last().finalStandings()).isNotNull());

    assertThat(events.last().finalStandings()).allMatch(s -> s.ratingAfter() == null);
    verify(leaderboard, never()).updateRatings(any());
    ArgumentCaptor<MatchOutcome> outcome = ArgumentCaptor.forClass(MatchOutcome.class);
    verify(matches).record(outcome.capture());
    verify(wallet).payout(outcome.getValue().matchKey(), outcome.getValue().payouts());
    assertThat(events.lastBalanceByUser).containsEntry(1L, 1000L);
  }

  // --- Leaving and disconnecting -----------------------------------------------------------

  @Test
  void someoneLeavingMidHandIsFoldedAtOnceAndTheMatchEndsWhenOnlyOnePersonIsLeft() {
    when(matches.record(any())).thenReturn(new MatchRecord(Map.of(), Map.of()));
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 5)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);

    service.leave(code, BOB);

    RoomSnapshot settled = first(s -> s.status() == RoomStatus.SHOWDOWN);
    assertThat(player(settled, "u2").folded()).isTrue();
    assertThat(player(settled, "u2").sittingOut()).isTrue();
    assertThat(player(settled, "u1").stack()).as("Bob's big blind stays behind").isEqualTo(510);
    // Bob is free to sit elsewhere straight away.
    assertThat(service.create(BOB, table(2, 3)).room().players()).hasSize(1);

    // Alice is not made to play four more hands against an empty chair.
    await().atMost(PATIENCE).untilAsserted(
        () -> assertThat(service.view(code, ALICE).room().finalStandings()).isNotNull());
    ArgumentCaptor<MatchOutcome> outcome = ArgumentCaptor.forClass(MatchOutcome.class);
    verify(matches).record(outcome.capture());
    assertThat(outcome.getValue().hands()).isEqualTo(1);
    assertThat(outcome.getValue().payouts()).isEqualTo(Map.of(1L, 510L, 2L, 490L));
    assertThat(service.view(code, ALICE).room().players())
        .extracting(PlayerView::name).containsExactly("alice");
  }

  @Test
  void aMatchNobodyIsLeftToFinishSettlesChipsAsTheyStandAndIsNotRecorded() {
    // A long pause after each hand, so both players can walk out before the next deal.
    RoomService service = service(Duration.ofSeconds(30), Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 5)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);
    // Alice raises and Bob gives up his big blind, so Alice is 10 up.
    act(service, code, ALICE, ActionType.RAISE, 100);
    act(service, code, BOB, ActionType.FOLD, null);
    assertThat(events.last().status()).isEqualTo(RoomStatus.SHOWDOWN);

    service.leave(code, BOB);
    service.leave(code, ALICE);

    assertThat(events.last().closed()).isTrue();
    assertThat(service.listRooms()).isEmpty();
    verify(matches, never()).record(any());
    ArgumentCaptor<String> matchKey = ArgumentCaptor.forClass(String.class);
    verify(wallet).buyIn(matchKey.capture(), eq(List.of(1L, 2L)), eq(500L));
    // Not a refund of 500 each: walking out does not undo the chips Bob lost.
    verify(wallet).payout(matchKey.getValue(), Map.of(1L, 510L, 2L, 490L));
  }

  @Test
  void aHandStillInProgressIsSettledWhenTheLastPersonWalksOut() {
    RoomService service = service(Duration.ofSeconds(30), Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 5)).room().code();
    service.addBot(code, ALICE);
    service.start(code, ALICE);
    // Heads-up Alice is the button and acts first; she puts 100 in, then leaves the bot to it.
    act(service, code, ALICE, ActionType.RAISE, 100);

    service.leave(code, ALICE);

    assertThat(events.last().closed()).isTrue();
    verify(matches, never()).record(any());
    ArgumentCaptor<String> matchKey = ArgumentCaptor.forClass(String.class);
    verify(wallet).buyIn(matchKey.capture(), eq(List.of(1L)), eq(500L));
    // Leaving folds her hand: the chips she bet stay on the table, the rest come home -
    // unless the bot had already folded in the instant before, and the pot was hers.
    ArgumentCaptor<Map<Long, Long>> payouts = ArgumentCaptor.captor();
    verify(wallet).payout(eq(matchKey.getValue()), payouts.capture());
    assertThat(payouts.getValue().get(1L)).isIn(400L, 510L);
  }

  @Test
  void aPlayerDisconnectedForTooLongMidMatchSitsOutUntilTheyComeBack() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 5)).room().code();
    service.join(code, BOB);
    service.start(code, ALICE);
    assertThat(turn().playerId()).isEqualTo("u1");

    presence.sessionClosed(ALICE.id(), "session-1");
    service.userWentOffline(ALICE.id());
    assertThat(player(events.last(), "u1").connected()).isFalse();
    assertThat(player(events.last(), "u1").sittingOut()).as("still within the grace period")
        .isFalse();

    // Once the grace period is over the table stops waiting: her turn is folded for her,
    // long before her 30-second clock would have run out.
    await().atMost(PATIENCE).untilAsserted(() -> assertThat(events.snapshots)
        .anySatisfy(s -> {
          assertThat(s.handNumber()).isEqualTo(1);
          assertThat(player(s, "u1").sittingOut()).isTrue();
          assertThat(player(s, "u1").folded()).isTrue();
        }));
    assertThat(service.view(code, BOB).room().players()).as("she keeps her seat and chips")
        .hasSize(2);

    presence.sessionOpened(ALICE.id(), "session-1b");
    service.userCameOnline(ALICE.id());
    assertThat(player(events.last(), "u1").sittingOut()).isFalse();
    assertThat(player(events.last(), "u1").connected()).isTrue();
  }

  @Test
  void aDroppedPlayerKeepsTheirSeatIfTheyReturnWithinTheGracePeriod() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);

    presence.sessionClosed(BOB.id(), "session-2");
    service.userWentOffline(BOB.id());
    assertThat(events.last().players().get(1).connected()).isFalse();
    presence.sessionOpened(BOB.id(), "session-2b");
    service.userCameOnline(BOB.id());

    await().during(Duration.ofMillis(400)).atMost(PATIENCE).untilAsserted(
        () -> assertThat(service.view(code, ALICE).room().players()).hasSize(2));
    assertThat(events.last().players().get(1).connected()).isTrue();
  }

  @Test
  void aDroppedPlayerLosesTheirSeatInAWaitingRoomOnceTheGracePeriodEnds() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();
    service.join(code, BOB);

    presence.sessionClosed(BOB.id(), "session-2");
    service.userWentOffline(BOB.id());

    await().atMost(PATIENCE).untilAsserted(
        () -> assertThat(service.view(code, ALICE).room().players())
            .extracting(PlayerView::name).containsExactly("alice"));
  }

  @Test
  void chatIsLimitedToPeopleAtTheTable() {
    RoomService service = service(Duration.ofSeconds(30));
    String code = service.create(ALICE, table(2, 3)).room().code();

    service.chat(code, ALICE, "  good luck  ");

    assertThat(events.chat).singleElement()
        .satisfies(m -> {
          assertThat(m.text()).isEqualTo("good luck");
          assertThat(m.name()).isEqualTo("alice");
        });
    assertThatThrownBy(() -> service.chat(code, BOB, "hi")).isInstanceOf(ApiException.class);
    assertThatThrownBy(() -> service.chat(code, ALICE, "   ")).isInstanceOf(ApiException.class);
  }
}
