package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.TurnOptions;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Plays thousands of hands of random - but legal - poker and checks, after every single
 * step, the things that must hold no matter what the players do: chips are neither created
 * nor lost, nobody's stack goes negative, hidden cards stay hidden, every turn on offer is
 * a consistent one, and every hand comes to an end.
 */
class GameRoomPropertyTest {

  private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
  /** Far more steps than any real hand needs; reaching it means the hand is stuck. */
  private static final int MAX_STEPS_PER_HAND = 500;

  @Test
  void randomPlayNeverBreaksTheTable() {
    Random random = new Random(20261215);
    int hands = 0;
    for (int match = 0; match < 600; match++) {
      hands += playMatch(random, false);
    }
    assertThat(hands).isGreaterThan(3_000);
  }

  @Test
  void randomPlayWithPeopleWalkingOutNeverBreaksTheTable() {
    Random random = new Random(77);
    for (int match = 0; match < 400; match++) {
      playMatch(random, true);
    }
  }

  @Test
  void tablesOfBotsPlayWholeMatchesLegally() {
    Random random = new Random(5);
    for (int match = 0; match < 60; match++) {
      int seats = 2 + random.nextInt(5);
      GameRoom room = new GameRoom("ROOM01", "Bots", 6, 8, 10, NOW);
      for (int i = 0; i < seats; i++) {
        room.addBot(1000);
      }
      room.startMatch(NOW, "match-" + match);
      int total = seats * room.buyIn();
      while (room.hasMoreHands()) {
        room.startHand(random);
        check(room, total);
        for (int step = 0; room.status() == RoomStatus.PLAYING; step++) {
          assertThat(step).as("hand must end").isLessThan(MAX_STEPS_PER_HAND);
          if (room.isRunningOut()) {
            room.advanceRunout();
          } else {
            // What the bot wants must be legal as it stands, without the safety net.
            Seat actor = room.actor();
            TurnOptions turn = room.turn();
            BotStrategy.Spot spot = room.botSpot(actor);
            BotStrategy.Decision decision = BotStrategy.decide(spot, new Random(step));
            assertLegal(decision, turn);
            room.act(actor.playerId(), turn.actionId(), decision.type(), decision.amount());
          }
          check(room, total);
        }
      }
      MatchOutcome outcome = room.finishMatch(NOW);
      assertThat(outcome.standings().stream().mapToInt(Standing::netChips).sum()).isZero();
    }
  }

  private static void assertLegal(BotStrategy.Decision decision, TurnOptions turn) {
    switch (decision.type()) {
      case RAISE -> {
        assertThat(turn.canRaise()).isTrue();
        assertThat(decision.amount()).isBetween(turn.minRaiseTo(), turn.maxRaiseTo());
      }
      case CHECK -> assertThat(turn.toCall()).isZero();
      case CALL, FOLD -> assertThat(turn.toCall()).isPositive();
      default -> throw new AssertionError("Unexpected action " + decision.type());
    }
  }

  /** Plays one match of random legal actions and returns the number of hands dealt. */
  private static int playMatch(Random random, boolean withLeavers) {
    int seats = 2 + random.nextInt(5);
    int bigBlind = 2 * (1 + random.nextInt(50));
    GameRoom room = new GameRoom("ROOM01", "Fuzz", 6, 3 + random.nextInt(10), bigBlind, NOW);
    for (int i = 0; i < seats; i++) {
      room.addHuman(i + 1, "p" + (i + 1), 1000, true);
    }
    room.startMatch(NOW, "match");
    int total = seats * room.buyIn();
    int hands = 0;
    long lastActionId = -1;

    while (room.hasMoreHands()) {
      room.startHand(random);
      hands++;
      check(room, total);
      for (int step = 0; room.status() == RoomStatus.PLAYING; step++) {
        assertThat(step).as("hand must end").isLessThan(MAX_STEPS_PER_HAND);
        if (withLeavers && random.nextInt(40) == 0) {
          List<Seat> present = room.seats().stream().filter(s -> !s.hasLeft()).toList();
          if (!present.isEmpty()) {
            room.leave(present.get(random.nextInt(present.size())).playerId());
          }
        } else if (room.isRunningOut()) {
          room.advanceRunout();
        } else if (room.actor().isSittingOut()) {
          room.actForAutopilot(random);
        } else if (random.nextInt(25) == 0) {
          room.actOnTimeout();
        } else {
          TurnOptions turn = room.turn();
          assertThat(turn.actionId()).as("each decision has a new id").isGreaterThan(lastActionId);
          lastActionId = turn.actionId();
          randomAction(room, turn, random);
        }
        check(room, total);
      }
      checkSettled(room);
    }

    if (room.status() == RoomStatus.SHOWDOWN) {
      MatchOutcome outcome = room.finishMatch(NOW);
      assertThat(outcome.standings().stream().mapToInt(Standing::netChips).sum()).isZero();
      assertThat(outcome.payouts().values().stream().mapToLong(Long::longValue).sum())
          .isEqualTo(total);
      assertThat(outcome.standings()).allSatisfy(s ->
          assertThat(s.placement()).isBetween(1, seats));
      assertThat(outcome.standings().get(0).placement()).isEqualTo(1);
    }
    return hands;
  }

  private static void randomAction(GameRoom room, TurnOptions turn, Random random) {
    String player = turn.playerId();
    int roll = random.nextInt(100);
    if (turn.canRaise() && roll < 30) {
      int amount;
      int choice = random.nextInt(10);
      if (choice == 0) {
        amount = turn.maxRaiseTo();
      } else if (choice < 4) {
        amount = turn.minRaiseTo();
      } else {
        amount = turn.minRaiseTo()
            + random.nextInt(turn.maxRaiseTo() - turn.minRaiseTo() + 1);
      }
      room.act(player, turn.actionId(), ActionType.RAISE, amount);
    } else if (roll < 42 && turn.toCall() > 0) {
      room.act(player, turn.actionId(), ActionType.FOLD, null);
    } else if (turn.toCall() == 0) {
      room.act(player, turn.actionId(), ActionType.CHECK, null);
    } else {
      room.act(player, turn.actionId(), ActionType.CALL, null);
    }
  }

  /** The invariants that hold at every moment of a match. */
  private static void check(GameRoom room, int total) {
    RoomSnapshot snapshot = room.snapshot(NOW);
    int stacks = snapshot.players().stream().mapToInt(PlayerView::stack).sum();
    int inTheMiddle = room.pot();
    assertThat(stacks + inTheMiddle).as("chips are conserved").isEqualTo(total);

    for (int i = 0; i < snapshot.players().size(); i++) {
      PlayerView player = snapshot.players().get(i);
      Seat seat = room.seats().get(i);
      assertThat(player.stack()).isNotNegative();
      assertThat(player.bet()).isNotNegative();
      assertThat(seat.committed()).isGreaterThanOrEqualTo(player.bet());
      if (player.allIn() && snapshot.status() == RoomStatus.PLAYING) {
        assertThat(player.stack()).isZero();
      }
      boolean mayBePublic = (room.isRunningOut() && player.inHand() && !player.folded())
          || (snapshot.status() == RoomStatus.SHOWDOWN && seat.hasShown());
      if (!mayBePublic) {
        assertThat(player.holeCards()).as("hidden cards stay hidden").isNull();
      }
    }

    assertThat(snapshot.board()).hasSizeLessThanOrEqualTo(5);
    if (snapshot.status() == RoomStatus.PLAYING) {
      assertThat(snapshot.board()).hasSize(snapshot.street().boardCards());
      assertThat(snapshot.pot()).isEqualTo(inTheMiddle);
    }

    TurnOptions turn = snapshot.turn();
    if (turn == null) {
      assertThat(snapshot.status() != RoomStatus.PLAYING || room.isRunningOut()).isTrue();
      return;
    }
    assertThat(room.isRunningOut()).isFalse();
    PlayerView actor = snapshot.players().stream()
        .filter(p -> p.playerId().equals(turn.playerId())).findFirst().orElseThrow();
    assertThat(actor.inHand()).isTrue();
    assertThat(actor.folded()).isFalse();
    assertThat(actor.allIn()).isFalse();
    assertThat(actor.stack()).isPositive();
    assertThat(turn.toCall()).isBetween(0, actor.stack());
    assertThat(turn.toCall())
        .isEqualTo(Math.min(actor.stack(), snapshot.currentBet() - actor.bet()));
    assertThat(turn.maxRaiseTo()).isEqualTo(actor.bet() + actor.stack());
    assertThat(turn.minRaiseTo()).isLessThanOrEqualTo(turn.maxRaiseTo());
    if (turn.canRaise()) {
      assertThat(turn.minRaiseTo()).isGreaterThan(snapshot.currentBet());
      assertThat(snapshot.players().stream()
          .anyMatch(p -> p != actor && p.inHand() && !p.folded() && !p.allIn()))
          .as("a raise needs someone who can answer it").isTrue();
    }
    // Somebody is always left to contest the pot with the seat that is asked to act.
    assertThat(snapshot.players().stream().filter(p -> p.inHand() && !p.folded()).count())
        .isGreaterThanOrEqualTo(2);
  }

  /** What must be true of a hand once it is settled. */
  private static void checkSettled(GameRoom room) {
    assertThat(room.status()).isEqualTo(RoomStatus.SHOWDOWN);
    HandResult result = room.snapshot(NOW).showdown();
    assertThat(result.entries().stream().mapToInt(HandResult.Entry::chips).sum())
        .as("a hand is zero-sum").isZero();
    assertThat(result.entries().stream().mapToInt(HandResult.Entry::won).sum())
        .isEqualTo(result.pot());
    assertThat(result.pots().stream().mapToInt(HandResult.Pot::amount).sum())
        .isEqualTo(result.pot());
    assertThat(result.pots()).allSatisfy(pot -> assertThat(pot.winnerIds()).isNotEmpty());
    for (HandResult.Entry entry : result.entries()) {
      assertThat(entry.won()).isNotNegative();
      assertThat(entry.winner()).isEqualTo(entry.won() > 0);
      if (entry.shown()) {
        assertThat(entry.folded()).isFalse();
        assertThat(entry.cards()).hasSize(2);
        assertThat(entry.bestCards()).hasSize(5);
        assertThat(entry.handRank()).isNotNull();
      } else {
        assertThat(entry.cards()).isNull();
        assertThat(entry.bestCards()).isNull();
        assertThat(entry.handRank()).isNull();
      }
    }
    boolean anyShown = result.entries().stream().anyMatch(HandResult.Entry::shown);
    assertThat(anyShown).isEqualTo(!room.wasUncontested());
  }
}
