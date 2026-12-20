package com.cardarena.server.game.model;

import static com.cardarena.server.game.model.Table.NOW;
import static com.cardarena.server.game.model.Table.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cardarena.engine.hand.HandRank;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.TurnOptions;
import com.cardarena.server.support.Cards;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The rules of the table, exercised without Spring, sockets or timers. Unless a test says
 * otherwise the big blind is 10, so the small blind is 5 and every stack starts at 500.
 */
class GameRoomTest {

  @Nested
  class Seating {

    @Test
    void theFirstHumanBecomesHostAndBotsFillSeats() {
      GameRoom room = new GameRoom("ROOM01", "Table", 3, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      Seat bot = room.addBot(1000);
      assertThat(room.hostPlayerId()).isEqualTo("u1");
      assertThat(bot.isBot()).isTrue();
      assertThat(room.summary().players()).isZero(); // refreshed on touch
      room.touch(NOW);
      assertThat(room.summary().players()).isEqualTo(2);
      assertThat(room.summary().bigBlind()).isEqualTo(10);
      assertThat(room.summary().totalHands()).isEqualTo(5);
    }

    @Test
    void aFullRoomAndADuplicateSeatAreRefused() {
      GameRoom room = new GameRoom("ROOM01", "Table", 2, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      assertThatThrownBy(() -> room.addHuman(1, "jade", 1000, true))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("already seated");
      room.addBot(1000);
      assertThatThrownBy(() -> room.addHuman(2, "river", 1000, true))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("full");
    }

    @Test
    void aMatchNeedsTwoSeats() {
      GameRoom room = new GameRoom("ROOM01", "Table", 2, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      assertThatThrownBy(room::checkCanStart)
          .isInstanceOf(GameRuleException.class).hasMessageContaining("two players");
    }

    @Test
    void nobodyCanSitDownDuringAMatch() {
      Table table = new Table(2).deal("");
      assertThatThrownBy(() -> table.room.addHuman(9, "late", 1000, true))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("in progress");
      assertThatThrownBy(() -> table.room.addBot(1000))
          .isInstanceOf(GameRuleException.class);
    }

    @Test
    void theBigBlindMustBeEvenSoTheSmallBlindIsWhole() {
      assertThatThrownBy(() -> new GameRoom("ROOM01", "Table", 2, 5, 15, NOW))
          .isInstanceOf(GameRuleException.class);
    }

    @Test
    void theBuyInIsFiftyBigBlinds() {
      GameRoom room = new GameRoom("ROOM01", "Table", 2, 5, 20, NOW);
      assertThat(room.buyIn()).isEqualTo(1000);
      assertThat(room.smallBlind()).isEqualTo(10);
    }
  }

  @Nested
  class BlindsAndPositions {

    @Test
    void threeHandedTheBlindsSitLeftOfTheButtonAndTheButtonActsFirst() {
      Table table = new Table(3).deal("");
      RoomSnapshot snapshot = table.snapshot();

      assertThat(snapshot.status()).isEqualTo(RoomStatus.PLAYING);
      assertThat(snapshot.handNumber()).isEqualTo(1);
      assertThat(snapshot.street()).isEqualTo(Street.PREFLOP);
      assertThat(snapshot.board()).isEmpty();
      assertThat(snapshot.dealerId()).isEqualTo(id(0));
      assertThat(snapshot.smallBlindId()).isEqualTo(id(1));
      assertThat(snapshot.bigBlindId()).isEqualTo(id(2));
      assertThat(snapshot.smallBlind()).isEqualTo(5);
      assertThat(snapshot.pot()).isEqualTo(15);
      assertThat(snapshot.currentBet()).isEqualTo(10);

      assertThat(table.view(1).bet()).isEqualTo(5);
      assertThat(table.view(1).stack()).isEqualTo(495);
      assertThat(table.view(1).lastAction()).isEqualTo(new SeatAction(ActionType.SMALL_BLIND, 5));
      assertThat(table.view(2).bet()).isEqualTo(10);
      assertThat(table.view(2).lastAction()).isEqualTo(new SeatAction(ActionType.BIG_BLIND, 10));
      assertThat(table.view(0).inHand()).isTrue();

      TurnOptions turn = snapshot.turn();
      assertThat(turn.playerId()).isEqualTo(id(0));
      assertThat(turn.toCall()).isEqualTo(10);
      assertThat(turn.canRaise()).isTrue();
      assertThat(turn.minRaiseTo()).isEqualTo(20);
      assertThat(turn.maxRaiseTo()).isEqualTo(500);
    }

    @Test
    void headsUpTheButtonPostsTheSmallBlindAndActsFirstOnlyBeforeTheFlop() {
      Table table = new Table(2).deal("");
      RoomSnapshot snapshot = table.snapshot();
      assertThat(snapshot.dealerId()).isEqualTo(id(0));
      assertThat(snapshot.smallBlindId()).isEqualTo(id(0));
      assertThat(snapshot.bigBlindId()).isEqualTo(id(1));
      assertThat(snapshot.turn().playerId()).isEqualTo(id(0));
      assertThat(snapshot.turn().toCall()).isEqualTo(5);

      table.call(0).check(1);

      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
    }

    @Test
    void theBigBlindGetsAnOptionWhenNobodyRaised() {
      Table table = new Table(3).deal("").call(0).call(1);

      TurnOptions option = table.turn();
      assertThat(option.playerId()).isEqualTo(id(2));
      assertThat(option.toCall()).isZero();
      assertThat(option.canRaise()).isTrue();
      assertThat(table.room.street()).isEqualTo(Street.PREFLOP);

      table.check(2);
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.snapshot().pot()).isEqualTo(30);
    }

    @Test
    void aRaiseFromTheBigBlindReopensTheBetting() {
      Table table = new Table(3).deal("").call(0).call(1).raiseTo(2, 30);

      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.turn().toCall()).isEqualTo(20);
      assertThat(table.turn().canRaise()).isTrue();
      assertThat(table.view(2).lastAction()).isEqualTo(new SeatAction(ActionType.RAISE, 30));
    }

    @Test
    void afterTheFlopTheFirstSeatLeftOfTheButtonActsFirst() {
      Table table = new Table(3).deal("").call(0).call(1).check(2);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      table.check(1);
      assertThat(table.turn().playerId()).isEqualTo(id(2));
      table.check(2);
      assertThat(table.turn().playerId()).isEqualTo(id(0));
    }

    @Test
    void theButtonMovesOneSeatEachHand() {
      Table table = new Table(3).deal("").fold(0).fold(1);
      assertThat(table.snapshot().dealerId()).isEqualTo(id(0));
      table.deal("");
      assertThat(table.snapshot().dealerId()).isEqualTo(id(1));
      assertThat(table.snapshot().smallBlindId()).isEqualTo(id(2));
      assertThat(table.snapshot().bigBlindId()).isEqualTo(id(0));
      assertThat(table.turn().playerId()).isEqualTo(id(1));
    }

    @Test
    void aShortBigBlindIsAllInButTheBetToMatchIsStillTheFullBlind() {
      Table table = new Table(3).stack(2, 6).deal("");

      assertThat(table.view(2).bet()).isEqualTo(6);
      assertThat(table.view(2).allIn()).isTrue();
      assertThat(table.view(2).lastAction()).isEqualTo(new SeatAction(ActionType.ALL_IN, 6));
      assertThat(table.snapshot().currentBet()).isEqualTo(10);
      assertThat(table.turn().toCall()).isEqualTo(10);

      table.call(0).call(1);
      // Two seats can still bet against each other, so play goes on to the flop.
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      assertThat(table.snapshot().pot()).isEqualTo(26);
    }

    @Test
    void aShortSmallBlindHeadsUpGoesStraightToTheRunOut() {
      Table table = new Table(2).stack(0, 3).deal("");

      assertThat(table.room.isRunningOut()).isTrue();
      assertThat(table.turn()).isNull();
      // The big blind gets back the seven chips nobody could match.
      assertThat(table.stackOf(1)).isEqualTo(497);
      assertThat(table.snapshot().pot()).isEqualTo(6);
    }
  }

  @Nested
  class Betting {

    @Test
    void aRaiseMustBeAtLeastTheSizeOfTheLastOne() {
      Table table = new Table(3).deal("");
      assertThatThrownBy(() -> table.raiseTo(0, 15))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("between 20 and 500");

      table.raiseTo(0, 40); // a raise of 30 over the big blind
      assertThat(table.snapshot().currentBet()).isEqualTo(40);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      assertThat(table.turn().toCall()).isEqualTo(35);
      assertThat(table.turn().minRaiseTo()).isEqualTo(70);
      assertThatThrownBy(() -> table.raiseTo(1, 69)).isInstanceOf(GameRuleException.class);
      table.raiseTo(1, 70);
      assertThat(table.turn().minRaiseTo()).isEqualTo(100);
    }

    @Test
    void nobodyCanBetMoreThanTheirStack() {
      Table table = new Table(3).deal("");
      assertThatThrownBy(() -> table.raiseTo(0, 501)).isInstanceOf(GameRuleException.class);
      table.raiseTo(0, 500);
      assertThat(table.view(0).allIn()).isTrue();
      assertThat(table.view(0).stack()).isZero();
      assertThat(table.view(0).lastAction()).isEqualTo(new SeatAction(ActionType.ALL_IN, 500));
    }

    @Test
    void theFirstBetAfterTheFlopIsABetAndMustBeAtLeastTheBigBlind() {
      Table table = new Table(2).deal("").call(0).check(1);
      assertThat(table.turn().minRaiseTo()).isEqualTo(10);
      assertThatThrownBy(() -> table.raiseTo(1, 5)).isInstanceOf(GameRuleException.class);
      table.raiseTo(1, 25);
      assertThat(table.view(1).lastAction()).isEqualTo(new SeatAction(ActionType.BET, 25));
      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.turn().toCall()).isEqualTo(25);
      assertThat(table.turn().minRaiseTo()).isEqualTo(50);
    }

    @Test
    void youCannotCheckFacingABet() {
      Table table = new Table(3).deal("");
      assertThatThrownBy(() -> table.check(0))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("cannot check");
    }

    @Test
    void callingWithNothingToCallIsACheck() {
      Table table = new Table(2).deal("").call(0).call(1);
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.stackOf(1)).isEqualTo(490);
    }

    @Test
    void aCallForMoreThanTheStackIsAnAllInForWhatIsThere() {
      Table table = new Table(2).stack(1, 60).deal("").raiseTo(0, 200);
      assertThat(table.turn().toCall()).isEqualTo(50);
      assertThat(table.turn().canRaise()).isFalse();
      table.call(1);
      assertThat(table.view(1).allIn()).isTrue();
      // The raiser gets back what the short stack could not cover.
      assertThat(table.stackOf(0)).isEqualTo(440);
      assertThat(table.snapshot().pot()).isEqualTo(120);
      assertThat(table.room.isRunningOut()).isTrue();
    }

    @Test
    void anAllInForLessThanAFullRaiseDoesNotReopenTheBetting() {
      // Button raises to 40; the small blind shoves 50 in total, only 10 more.
      Table table = new Table(3).stack(1, 50).deal("").raiseTo(0, 40);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      assertThat(table.turn().minRaiseTo()).isEqualTo(50); // capped at the stack
      table.raiseTo(1, 50);
      assertThat(table.view(1).lastAction()).isEqualTo(new SeatAction(ActionType.ALL_IN, 50));

      // The big blind has not acted yet, so it may still raise - by a full raise.
      assertThat(table.turn().playerId()).isEqualTo(id(2));
      assertThat(table.turn().canRaise()).isTrue();
      assertThat(table.turn().minRaiseTo()).isEqualTo(80);
      table.call(2);

      // The original raiser has acted: it may call the extra 10 or fold, not raise again.
      TurnOptions turn = table.turn();
      assertThat(turn.playerId()).isEqualTo(id(0));
      assertThat(turn.toCall()).isEqualTo(10);
      assertThat(turn.canRaise()).isFalse();
      assertThatThrownBy(() -> table.raiseTo(0, 200))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("cannot raise");

      table.call(0);
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.snapshot().pot()).isEqualTo(150);
    }

    @Test
    void shortAllInsThatAddUpToAFullRaiseDoReopenTheBetting() {
      // Seat 3 raises to 40. Seat 0 shoves 55 and seat 1 shoves 75: neither is a full
      // raise of 30 alone, but together they are 35 over the 40.
      Table table = new Table(4).stack(0, 55).stack(1, 75).deal("")
          .raiseTo(3, 40).allIn(0).allIn(1).fold(2);

      TurnOptions turn = table.turn();
      assertThat(turn.playerId()).isEqualTo(id(3));
      assertThat(turn.toCall()).isEqualTo(35);
      assertThat(turn.canRaise()).isFalse(); // ...but nobody is left with chips to answer
    }

    @Test
    void aReopenedBettingLetsTheOriginalRaiserRaiseAgain() {
      Table table = new Table(5).stack(0, 55).stack(1, 75).deal("")
          .raiseTo(3, 40).call(4).allIn(0).allIn(1).fold(2);

      TurnOptions turn = table.turn();
      assertThat(turn.playerId()).isEqualTo(id(3));
      assertThat(turn.canRaise()).isTrue();
      assertThat(turn.minRaiseTo()).isEqualTo(105);
    }

    @Test
    void aSeatCannotRaiseWhenEveryoneElseIsAllIn() {
      Table table = new Table(2).stack(0, 100).deal("").raiseTo(0, 100);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      assertThat(table.turn().toCall()).isEqualTo(90);
      assertThat(table.turn().canRaise()).isFalse();
    }

    @Test
    void actionsAreRecordedOnTheSeatAndClearedOnTheNextStreetExceptFolds() {
      Table table = new Table(3).deal("").call(0).fold(1).check(2);
      assertThat(table.view(0).lastAction()).isNull();
      assertThat(table.view(0).bet()).isZero();
      assertThat(table.view(1).lastAction()).isEqualTo(new SeatAction(ActionType.FOLD, 0));
      assertThat(table.view(1).folded()).isTrue();
      table.check(2);
      assertThat(table.view(2).lastAction()).isEqualTo(new SeatAction(ActionType.CHECK, 0));
    }
  }

  @Nested
  class TurnsAndClocks {

    @Test
    void onlyTheSeatToActMayAct() {
      Table table = new Table(3).deal("");
      long version = table.room.phaseId();
      assertThatThrownBy(() -> table.room.act(id(1), table.turn().actionId(),
          ActionType.CALL, null))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("not your turn");
      assertThat(table.room.phaseId()).isEqualTo(version);
      assertThat(table.turn().playerId()).isEqualTo(id(0));
    }

    @Test
    void anActionForAnEarlierTurnIsRejected() {
      Table table = new Table(2).deal("");
      long first = table.turn().actionId();
      table.call(0).check(1); // flop; seat 1 then seat 0 to act
      table.check(1);
      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.turn().actionId()).isGreaterThan(first);

      // A duplicate of seat 0's preflop call arrives late: same seat, but the wrong turn.
      assertThatThrownBy(() -> table.room.act(id(0), first, ActionType.CALL, null))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("out of date");
      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.stackOf(0)).isEqualTo(490);
    }

    @Test
    void everyNewDecisionGetsANewActionId() {
      Table table = new Table(2).deal("");
      long a = table.turn().actionId();
      table.call(0);
      long b = table.turn().actionId();
      table.check(1);
      long c = table.turn().actionId();
      assertThat(List.of(a, b, c)).doesNotHaveDuplicates().isSorted();
    }

    @Test
    void nothingCanBeDoneBetweenHands() {
      Table table = new Table(2).deal("").fold(0);
      assertThatThrownBy(() -> table.room.act(id(1), 1, ActionType.CHECK, null))
          .isInstanceOf(GameRuleException.class).hasMessageContaining("nothing to act on");
    }

    @Test
    void playersMaySendOnlyTheFourBasicActions() {
      Table table = new Table(2).deal("");
      assertThatThrownBy(() -> table.act(0, ActionType.ALL_IN, null))
          .isInstanceOf(GameRuleException.class);
      assertThatThrownBy(() -> table.act(0, ActionType.BIG_BLIND, null))
          .isInstanceOf(GameRuleException.class);
    }

    @Test
    void aTimeoutFoldsWhenThereIsABetToCall() {
      Table table = new Table(3).deal("");
      table.room.actOnTimeout();
      assertThat(table.view(0).folded()).isTrue();
      assertThat(table.stackOf(0)).isEqualTo(500);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
    }

    @Test
    void aTimeoutChecksWhenThatIsFree() {
      Table table = new Table(2).deal("").call(0);
      table.room.actOnTimeout();
      assertThat(table.view(1).folded()).isFalse();
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
    }

    @Test
    void theAutopilotLeavesPresentHumansAlone() {
      Table table = new Table(2).deal("");
      table.room.actForAutopilot(new Random(1));
      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.view(0).folded()).isFalse();
    }
  }

  @Nested
  class Showdown {

    @Test
    void theBestHandWinsAndBothHandsAreShown() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .raiseTo(0, 30).call(1).checkDown();

      HandResult result = table.result();
      assertThat(result.handNumber()).isEqualTo(1);
      assertThat(result.board()).isEqualTo(Cards.of("2c 7d 9h Js 3c"));
      assertThat(result.pot()).isEqualTo(60);
      assertThat(result.pots()).containsExactly(new HandResult.Pot(60, List.of(id(0))));

      HandResult.Entry winner = result.entries().get(0);
      assertThat(winner.playerId()).isEqualTo(id(0));
      assertThat(winner.winner()).isTrue();
      assertThat(winner.shown()).isTrue();
      assertThat(winner.cards()).isEqualTo(Cards.of("As Ad"));
      assertThat(winner.handRank()).isEqualTo(HandRank.PAIR);
      assertThat(winner.bestCards()).isEqualTo(Cards.of("Ad As Js 9h 7d"));
      assertThat(winner.won()).isEqualTo(60);
      assertThat(winner.chips()).isEqualTo(30);

      HandResult.Entry loser = result.entries().get(1);
      assertThat(loser.winner()).isFalse();
      assertThat(loser.shown()).isTrue();
      assertThat(loser.chips()).isEqualTo(-30);
      assertThat(table.stackOf(0)).isEqualTo(530);
      assertThat(table.stackOf(1)).isEqualTo(470);

      // At showdown the shown cards are public, the bets are swept and nobody is to act.
      RoomSnapshot snapshot = table.snapshot();
      assertThat(snapshot.status()).isEqualTo(RoomStatus.SHOWDOWN);
      assertThat(snapshot.turn()).isNull();
      assertThat(snapshot.pot()).isEqualTo(60);
      assertThat(snapshot.players()).allSatisfy(p -> {
        assertThat(p.bet()).isZero();
        assertThat(p.holeCards()).hasSize(2);
      });
    }

    @Test
    void whenEveryoneFoldsTheWinnerTakesThePotWithoutShowing() {
      Table table = new Table(3).deal("", "As Ad").raiseTo(0, 100).fold(1).fold(2);

      HandResult result = table.result();
      // Only the 10 that was matched stays in: the rest of the raise goes back.
      assertThat(result.pot()).isEqualTo(25);
      assertThat(result.board()).isEmpty();
      HandResult.Entry winner = result.entries().get(0);
      assertThat(winner.playerId()).isEqualTo(id(0));
      assertThat(winner.winner()).isTrue();
      assertThat(winner.shown()).isFalse();
      assertThat(winner.cards()).isNull();
      assertThat(winner.handRank()).isNull();
      assertThat(winner.bestCards()).isNull();
      assertThat(winner.won()).isEqualTo(25);
      assertThat(winner.chips()).isEqualTo(15);
      assertThat(table.entry(1).folded()).isTrue();
      assertThat(table.entry(1).chips()).isEqualTo(-5);
      assertThat(table.entry(2).chips()).isEqualTo(-10);
      assertThat(table.stackOf(0)).isEqualTo(515);
      assertThat(table.room.wasUncontested()).isTrue();
      assertThat(table.snapshot().players()).allSatisfy(p -> assertThat(p.holeCards()).isNull());
    }

    @Test
    void anUncalledBetOnTheRiverIsReturnedBeforeThePotIsAwarded() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .call(0).check(1)    // preflop
          .check(1).check(0)   // flop
          .check(1).check(0)   // turn
          .check(1).raiseTo(0, 200).fold(1);

      assertThat(table.result().pot()).isEqualTo(20);
      assertThat(table.stackOf(0)).isEqualTo(510);
      assertThat(table.stackOf(1)).isEqualTo(490);
    }

    @Test
    void aFoldedHandIsNeverShown() {
      Table table = new Table(3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd", "Qs Qd")
          .call(0).fold(1).check(2).checkDown();

      HandResult.Entry folded = table.entry(1);
      assertThat(folded.folded()).isTrue();
      assertThat(folded.shown()).isFalse();
      assertThat(folded.cards()).isNull();
      assertThat(table.result().entries().get(2)).isEqualTo(folded); // folds come last
      assertThat(table.view(1).holeCards()).isNull();
      assertThat(table.view(0).holeCards()).isEqualTo(Cards.of("As Ad"));
    }

    @Test
    void equalHandsSplitThePotAndTheOddChipGoesLeftOfTheButton() {
      // The board is a royal flush, so both callers play it. The small blind's 5 is dead
      // money, which makes the pot an odd 25.
      Table table = new Table(3)
          .deal("As Ks Qs Js Ts", "2c 3d", "4c 5d", "6c 7d")
          .call(0).fold(1).check(2).checkDown();

      HandResult result = table.result();
      assertThat(result.pot()).isEqualTo(25);
      assertThat(result.pots()).hasSize(1);
      assertThat(result.pots().get(0).winnerIds()).containsExactly(id(2), id(0));
      // Seat 2 sits nearer the button's left than the button itself, so it gets 13.
      assertThat(table.entry(2).won()).isEqualTo(13);
      assertThat(table.entry(0).won()).isEqualTo(12);
      assertThat(table.entry(0).handRank()).isEqualTo(HandRank.ROYAL_FLUSH);
      assertThat(table.stackOf(2)).isEqualTo(503);
      assertThat(table.stackOf(0)).isEqualTo(502);
      assertThat(table.stackOf(1)).isEqualTo(495);
    }

    @Test
    void threeAllInsOfDifferentSizesMakeAMainPotAndTwoSidePots() {
      // Stacks 100 / 250 / 500 / 500; the shortest stack has the best hand, and so on up.
      Table table = new Table(4).stack(0, 100).stack(1, 250)
          .deal("3c 5d 9h Js 4c", "As Ad", "Ks Kd", "Qs Qd", "7h 2d")
          .allIn(3).call(0).call(1).call(2);

      assertThat(table.room.isRunningOut()).isTrue();
      table.runOut();

      HandResult result = table.result();
      assertThat(result.pot()).isEqualTo(1350);
      assertThat(result.pots()).containsExactly(
          new HandResult.Pot(400, List.of(id(0))),   // 100 from each of four
          new HandResult.Pot(450, List.of(id(1))),   // the next 150 from each of three
          new HandResult.Pot(500, List.of(id(2))));  // the last 250 from each of two
      assertThat(table.stackOf(0)).isEqualTo(400);
      assertThat(table.stackOf(1)).isEqualTo(450);
      assertThat(table.stackOf(2)).isEqualTo(500);
      assertThat(table.stackOf(3)).isZero();
      assertThat(table.entry(0).chips()).isEqualTo(300);
      assertThat(table.entry(1).chips()).isEqualTo(200);
      assertThat(table.entry(2).chips()).isZero();
      assertThat(table.entry(3).chips()).isEqualTo(-500);
      assertThat(result.entries()).extracting(HandResult.Entry::playerId)
          .containsExactly(id(0), id(1), id(2), id(3));
      assertThat(result.entries().stream().mapToInt(HandResult.Entry::chips).sum()).isZero();
    }

    @Test
    void aSidePotCanGoToAWorseHandThanTheMainPot() {
      // The short stack wins only what it could match; the rest is between the other two.
      Table table = new Table(3).stack(0, 50)
          .deal("3c 5d 9h Js 4c", "As Ad", "7h 2d", "Ks Kd")
          .allIn(0).raiseTo(1, 200).call(2).checkDown();

      HandResult result = table.result();
      assertThat(result.pots()).containsExactly(
          new HandResult.Pot(150, List.of(id(0))),
          new HandResult.Pot(300, List.of(id(2))));
      assertThat(table.stackOf(0)).isEqualTo(150);
      assertThat(table.stackOf(2)).isEqualTo(600);
      assertThat(table.stackOf(1)).isEqualTo(300);
    }

    @Test
    void chipsFromAFoldedSeatStayInThePots() {
      Table table = new Table(3)
          .deal("3c 5d 9h Js 4c", "As Ad", "7h 2d", "Ks Kd")
          .raiseTo(0, 30).call(1).call(2)   // pot 90
          .check(1).check(2).raiseTo(0, 50).fold(1).call(2)
          .checkDown();

      assertThat(table.result().pot()).isEqualTo(190);
      assertThat(table.stackOf(0)).isEqualTo(610);
      assertThat(table.entry(1).chips()).isEqualTo(-30);
    }
  }

  @Nested
  class RunOut {

    @Test
    void whenNobodyCanBetTheHandsAreTurnedUpAndTheBoardDealtStreetByStreet() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .allIn(0).call(1);

      RoomSnapshot snapshot = table.snapshot();
      assertThat(table.room.isRunningOut()).isTrue();
      assertThat(snapshot.status()).isEqualTo(RoomStatus.PLAYING);
      assertThat(snapshot.turn()).isNull();
      assertThat(snapshot.street()).isEqualTo(Street.PREFLOP);
      assertThat(snapshot.board()).isEmpty();
      assertThat(snapshot.pot()).isEqualTo(1000);
      assertThat(table.view(0).holeCards()).isEqualTo(Cards.of("As Ad"));
      assertThat(table.view(1).holeCards()).isEqualTo(Cards.of("Ks Kd"));

      table.room.advanceRunout();
      assertThat(table.snapshot().street()).isEqualTo(Street.FLOP);
      assertThat(table.snapshot().board()).isEqualTo(Cards.of("2c 7d 9h"));
      table.room.advanceRunout();
      assertThat(table.snapshot().board()).hasSize(4);
      table.room.advanceRunout();
      assertThat(table.snapshot().street()).isEqualTo(Street.RIVER);
      assertThat(table.snapshot().board()).hasSize(5);
      assertThat(table.room.isRunningOut()).isTrue();

      table.room.advanceRunout();
      assertThat(table.room.status()).isEqualTo(RoomStatus.SHOWDOWN);
      assertThat(table.room.isRunningOut()).isFalse();
      assertThat(table.stackOf(0)).isEqualTo(1000);
    }

    @Test
    void anAllInCalledOnTheFlopRunsOutTheTurnAndRiver() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .call(0).check(1).allIn(1).call(0);
      assertThat(table.room.isRunningOut()).isTrue();
      assertThat(table.snapshot().board()).hasSize(3);
      table.runOut();
      assertThat(table.result().board()).hasSize(5);
    }

    @Test
    void aFoldedSeatsCardsStayHiddenDuringARunOut() {
      Table table = new Table(3).deal("", "As Ad", "Ks Kd", "Qs Qd")
          .allIn(0).fold(1).call(2);
      assertThat(table.room.isRunningOut()).isTrue();
      assertThat(table.view(1).holeCards()).isNull();
      assertThat(table.view(0).holeCards()).hasSize(2);
      assertThat(table.view(2).holeCards()).hasSize(2);
    }

    @Test
    void aRunOutCannotBeAdvancedWhenThereIsNone() {
      Table table = new Table(2).deal("");
      assertThatThrownBy(table.room::advanceRunout).isInstanceOf(IllegalStateException.class);
    }
  }

  @Nested
  class Privacy {

    @Test
    void holeCardsAreNeverInThePublicSnapshotWhileBettingIsOpen() {
      Table table = new Table(3).deal("", "As Ad", "Ks Kd", "Qs Qd").call(0).call(1).check(2);
      assertThat(table.snapshot().players()).allSatisfy(p -> assertThat(p.holeCards()).isNull());
    }

    @Test
    void aPlayersPrivateViewHasTheirCardsAndTheirBestHandOnceThereIsABoard() {
      Table table = new Table(2).deal("Ac 7d 9h Js 3c", "As Ad", "Ks Kd");

      HandView preflop = table.room.handOf(1);
      assertThat(preflop.cards()).isEqualTo(Cards.of("As Ad"));
      assertThat(preflop.handNumber()).isEqualTo(1);
      assertThat(preflop.handRank()).as("two cards are already a pair").isEqualTo(HandRank.PAIR);
      assertThat(preflop.bestCards()).isEqualTo(Cards.of("As Ad"));
      assertThat(table.room.takeHandViewsChanged()).isTrue();
      assertThat(table.room.takeHandViewsChanged()).isFalse();

      table.call(0).check(1);
      assertThat(table.room.takeHandViewsChanged()).isTrue();
      HandView flop = table.room.handOf(1);
      assertThat(flop.handRank()).isEqualTo(HandRank.THREE_OF_A_KIND);
      assertThat(flop.bestCards()).isEqualTo(Cards.of("Ac Ad As 9h 7d"));
      assertThat(table.room.handOf(2).handRank()).isEqualTo(HandRank.PAIR);
    }

    @Test
    void beforeTheFlopUnpairedCardsAreAHighCardNamedByTheBiggerOne() {
      Table table = new Table(2).deal("", "7c Kd", "Ks Kh");

      HandView view = table.room.handOf(1);
      assertThat(view.handRank()).isEqualTo(HandRank.HIGH_CARD);
      assertThat(view.bestCards()).isEqualTo(Cards.of("Kd"));
    }

    @Test
    void aBigAllInIsRememberedAsAShoveFromTheNextHandOn() {
      Table table = new Table(2).deal("", "As Ad", "7c 2d");
      table.allIn(0);
      assertThat(table.seat(0).shoves()).as("not counted while the hand is on").isZero();
      // The bot-facing view of the spot: one seat at the price, no history yet.
      BotStrategy.Spot first = table.room.botSpot(table.seat(1));
      assertThat(first.facing()).isEqualTo(1);
      assertThat(first.pressure()).isZero();
      table.fold(1);

      table.deal("", "Ks Kd", "7h 2s");
      assertThat(table.seat(0).shoves()).isEqualTo(1);
      assertThat(table.seat(1).shoves()).isZero();
    }

    @Test
    void someoneNotInTheHandHasNoPrivateView() {
      Table table = new Table(2);
      assertThat(table.room.handOf(1)).isNull();
      table.deal("");
      assertThat(table.room.handOf(99)).isNull();
    }
  }

  @Nested
  class MatchFlow {

    @Test
    void aSeatThatLosesEverythingIsOutAndTheButtonSkipsIt() {
      // Hand 1: the small blind (seat 1) goes broke against the button.
      Table table = new Table(3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .allIn(0).call(1).fold(2).runOut();
      assertThat(table.stackOf(1)).isZero();
      assertThat(table.seat(1).bustedAtHand()).isEqualTo(1);
      assertThat(table.room.hasMoreHands()).isTrue();

      // Hand 2: the button passes over the empty seat 1 and lands on seat 2.
      table.deal("2c 7d 9h Js 3c", "As Ad", null, "Ks Kd");
      RoomSnapshot snapshot = table.snapshot();
      assertThat(snapshot.dealerId()).isEqualTo(id(2));
      assertThat(snapshot.smallBlindId()).isEqualTo(id(2));
      assertThat(snapshot.bigBlindId()).isEqualTo(id(0));
      assertThat(table.view(1).inHand()).isFalse();
      assertThat(table.view(1).stack()).isZero();
      assertThat(table.room.handOf(2)).isNull();
    }

    @Test
    void theMatchEndsEarlyWhenOneSeatHasAllTheChipsAndLaterBustsPlaceHigher() {
      Table table = new Table(3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .allIn(0).call(1).fold(2).runOut();
      table.deal("2c 7d 9h Js 3c", "As Ad", null, "Ks Kd")
          .allIn(2).call(0).runOut();

      assertThat(table.room.hasMoreHands()).isFalse();
      MatchOutcome outcome = table.room.finishMatch(NOW.plusSeconds(60));

      assertThat(outcome.hands()).isEqualTo(2);
      assertThat(outcome.bigBlind()).isEqualTo(10);
      assertThat(outcome.buyIn()).isEqualTo(500);
      assertThat(outcome.matchKey()).isEqualTo("match-key");
      assertThat(outcome.handLog()).hasSize(2);
      assertThat(outcome.standings()).extracting(Standing::playerId)
          .containsExactly(id(0), id(2), id(1));
      assertThat(outcome.standings()).extracting(Standing::placement).containsExactly(1, 2, 3);
      assertThat(outcome.standings()).extracting(Standing::netChips)
          .containsExactly(1000, -500, -500);
      assertThat(outcome.payouts()).isEqualTo(Map.of(1L, 1500L, 2L, 0L, 3L, 0L));

      RoomSnapshot snapshot = table.snapshot();
      assertThat(snapshot.status()).isEqualTo(RoomStatus.WAITING);
      assertThat(snapshot.finalStandings()).hasSize(3);
      assertThat(snapshot.street()).isNull();
      assertThat(snapshot.board()).isEmpty();
      assertThat(snapshot.dealerId()).isNull();
      assertThat(snapshot.players()).allSatisfy(p -> {
        assertThat(p.stack()).isZero();
        assertThat(p.inHand()).isFalse();
      });
    }

    @Test
    void seatsThatBustInTheSameHandShareAPlacement() {
      Table table = new Table(3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd", "Qs Qd")
          .allIn(0).call(1).call(2).runOut();
      MatchOutcome outcome = table.room.finishMatch(NOW);
      assertThat(outcome.standings()).extracting(Standing::placement).containsExactly(1, 2, 2);
    }

    @Test
    void theMatchEndsAfterTheConfiguredNumberOfHands() {
      Table table = new Table(2, 10, 3);
      for (int hand = 1; hand <= 3; hand++) {
        assertThat(table.room.hasMoreHands()).isTrue();
        table.deal("");
        table.act(hand % 2 == 1 ? 0 : 1, ActionType.FOLD, null); // the button folds its blind
      }
      assertThat(table.room.hasMoreHands()).isFalse();
      assertThatThrownBy(() -> table.deal("")).isInstanceOf(IllegalStateException.class);

      MatchOutcome outcome = table.room.finishMatch(NOW);
      assertThat(outcome.hands()).isEqualTo(3);
      // Seat 0 folded two small blinds, seat 1 folded one.
      assertThat(outcome.standings()).extracting(Standing::netChips).containsExactly(5, -5);
      assertThat(outcome.standings().get(0).playerId()).isEqualTo(id(1));
    }

    @Test
    void equalStacksShareFirstPlace() {
      Table table = new Table(2, 10, 4);
      for (int hand = 1; hand <= 4; hand++) {
        table.deal("");
        table.act(hand % 2 == 1 ? 0 : 1, ActionType.FOLD, null);
      }
      MatchOutcome outcome = table.room.finishMatch(NOW);
      assertThat(outcome.standings()).extracting(Standing::placement).containsExactly(1, 1);
      assertThat(outcome.standings()).extracting(Standing::netChips).containsExactly(0, 0);
    }

    @Test
    void aMatchCannotBeFinishedWhileHandsRemain() {
      Table table = new Table(2).deal("").fold(0);
      assertThatThrownBy(() -> table.room.finishMatch(NOW))
          .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aNewMatchStartsEveryoneAfreshWithTheButtonBackOnTheFirstSeat() {
      Table table = new Table(2, 10, 3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd").allIn(0).call(1).runOut();
      table.room.finishMatch(NOW);

      table.room.startMatch(NOW, "second");
      table.deal("");
      assertThat(table.snapshot().handNumber()).isEqualTo(1);
      assertThat(table.snapshot().dealerId()).isEqualTo(id(0));
      assertThat(table.snapshot().finalStandings()).isNull();
      assertThat(table.stackOf(0) + table.stackOf(1) + table.snapshot().pot()).isEqualTo(1000);
    }

    @Test
    void ratingChangesAreShownOnTheStandingsAndTheSeats() {
      Table table = new Table(2, 10, 3)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd").allIn(0).call(1).runOut();
      table.room.finishMatch(NOW);
      table.room.applyRatingChanges(Map.of(1L, new RatingChange(1000, 1016)));
      Standing first = table.snapshot().finalStandings().stream()
          .filter(s -> s.playerId().equals(id(0))).findFirst().orElseThrow();
      assertThat(first.ratingBefore()).isEqualTo(1000);
      assertThat(first.ratingAfter()).isEqualTo(1016);
      assertThat(table.view(0).rating()).isEqualTo(1016);
    }
  }

  @Nested
  class LeavingAndSittingOut {

    @Test
    void leavingOnYourTurnFoldsAndPassesTheTurnOn() {
      Table table = new Table(3).deal("");
      boolean freed = table.room.leave(id(0));

      assertThat(freed).isFalse();
      PlayerView gone = table.view(0);
      assertThat(gone.folded()).isTrue();
      assertThat(gone.sittingOut()).isTrue();
      assertThat(gone.connected()).isFalse();
      assertThat(table.turn().playerId()).isEqualTo(id(1));
    }

    @Test
    void leavingOutOfTurnFoldsWithoutDisturbingTheSeatToAct() {
      Table table = new Table(3).deal("");
      long actionId = table.turn().actionId();
      long phase = table.room.phaseId();
      table.room.leave(id(2));

      assertThat(table.view(2).folded()).isTrue();
      assertThat(table.turn().playerId()).isEqualTo(id(0));
      assertThat(table.turn().actionId()).isEqualTo(actionId);
      assertThat(table.room.phaseId()).isEqualTo(phase); // so the turn clock keeps running
    }

    @Test
    void leavingAHeadsUpHandGivesThePotToTheOtherSeatAndEndsTheMatch() {
      Table table = new Table(2).deal("").call(0);
      table.room.leave(id(0));

      assertThat(table.room.status()).isEqualTo(RoomStatus.SHOWDOWN);
      assertThat(table.stackOf(1)).isEqualTo(510);
      assertThat(table.stackOf(0)).isEqualTo(490);
      // Nobody is made to play on against an empty chair.
      assertThat(table.room.hasMoreHands()).isFalse();
      assertThat(table.room.hasActiveHumans()).isTrue();
      assertThat(table.room.hostPlayerId()).isEqualTo(id(1));
    }

    @Test
    void aLeaverWhoseFoldLeavesNothingToDecideClosesTheStreet() {
      // Seat 1 is all-in; seat 0 has called and seat 2 is yet to act when it leaves.
      Table table = new Table(3).stack(1, 5).deal("").call(0);
      assertThat(table.turn().playerId()).isEqualTo(id(2));
      table.room.leave(id(0));
      // The big blind has nobody left to bet against: the hand runs out.
      assertThat(table.turn()).isNull();
      assertThat(table.room.isRunningOut()).isTrue();
    }

    @Test
    void aBetLeftBehindByALeaverIsDeadMoneyAndIsNotReturned() {
      Table table = new Table(2).deal("").raiseTo(0, 100);
      table.room.leave(id(0));

      // Had the big blind folded instead, 90 of the raise would have gone back. Walking
      // out is not a way to take a bet back: all of it goes to the seat that stayed.
      assertThat(table.result().pot()).isEqualTo(110);
      assertThat(table.stackOf(0)).isEqualTo(400);
      assertThat(table.stackOf(1)).isEqualTo(600);
    }

    @Test
    void theOthersDoNotHaveToCallABetWhoseOwnerHasLeft() {
      Table table = new Table(3).deal("").raiseTo(0, 100);
      long before = table.turn().actionId();
      assertThat(table.turn().toCall()).isEqualTo(95);

      table.room.leave(id(0));

      // The price is the big blind again, and the small blind is asked afresh.
      assertThat(table.snapshot().currentBet()).isEqualTo(10);
      assertThat(table.turn().playerId()).isEqualTo(id(1));
      assertThat(table.turn().toCall()).isEqualTo(5);
      assertThat(table.turn().actionId()).isGreaterThan(before);
      assertThat(table.turn().minRaiseTo()).isEqualTo(20);

      table.call(1).check(2);
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
      assertThat(table.snapshot().pot()).as("the abandoned 100 stays in").isEqualTo(120);
      table.checkDown();
      assertThat(table.result().pot()).isEqualTo(120);
      assertThat(table.stackOf(0)).isEqualTo(400);
      assertThat(table.stackOf(1) + table.stackOf(2)).isEqualTo(1100);
    }

    @Test
    void anAllInSeatThatLeavesStaysInTheHand() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd").allIn(0).call(1);
      table.room.leave(id(0));
      assertThat(table.view(0).folded()).isFalse();
      table.runOut();
      assertThat(table.stackOf(0)).isEqualTo(1000);
    }

    @Test
    void aSeatThatLeftKeepsPostingBlindsAndIsPlayedByTheAutopilot() {
      Table table = new Table(3).deal("").fold(0).fold(1);
      table.room.leave(id(2));
      assertThat(table.room.hasMoreHands()).isTrue();

      table.deal(""); // button seat 1, small blind seat 2, big blind seat 0
      assertThat(table.view(2).inHand()).isTrue();
      assertThat(table.view(2).bet()).isEqualTo(5);
      table.call(1);
      assertThat(table.room.actor().playerId()).isEqualTo(id(2));
      assertThat(table.room.actor().isSittingOut()).isTrue();
      table.room.actForAutopilot(new Random(1));
      assertThat(table.view(2).folded()).isTrue();
      assertThat(table.turn().playerId()).isEqualTo(id(0));
    }

    @Test
    void theAutopilotChecksWhenThatIsFree() {
      Table table = new Table(3).deal("").call(0).call(1);
      table.room.sitOut(id(2));
      table.room.actForAutopilot(new Random(1));
      assertThat(table.view(2).folded()).isFalse();
      assertThat(table.room.street()).isEqualTo(Street.FLOP);
    }

    @Test
    void aLongDisconnectedPlayerSitsOutUntilTheyReconnect() {
      Table table = new Table(3).deal("");
      table.room.setConnected(id(0), false);
      table.room.sitOut(id(0));
      assertThat(table.view(0).sittingOut()).isTrue();
      assertThat(table.seat(0).isAutopilot()).isTrue();

      table.room.setConnected(id(0), true);
      assertThat(table.view(0).sittingOut()).isFalse();
      assertThat(table.view(0).connected()).isTrue();
    }

    @Test
    void nobodySitsOutOfAWaitingRoom() {
      GameRoom room = new GameRoom("ROOM01", "Table", 3, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      room.sitOut("u1");
      assertThat(room.snapshot(NOW).players().get(0).sittingOut()).isFalse();
    }

    @Test
    void leavingAWaitingRoomFreesTheSeatAndPassesTheHostOn() {
      GameRoom room = new GameRoom("ROOM01", "Table", 3, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      room.addHuman(2, "river", 1000, true);
      assertThat(room.leave("u1")).isTrue();
      assertThat(room.seats()).hasSize(1);
      assertThat(room.hostPlayerId()).isEqualTo("u2");
    }

    @Test
    void absentSeatsAreFreedWhenTheMatchEnds() {
      Table table = new Table(3).deal("");
      table.room.leave(id(0));
      table.room.setConnected(id(1), false);
      table.room.abortMatch();
      assertThat(table.room.pruneAbsentSeats()).extracting(Seat::playerId)
          .containsExactly(id(0), id(1));
      assertThat(table.room.seats()).extracting(Seat::playerId).containsExactly(id(2));
    }
  }

  @Nested
  class Abort {

    @Test
    void abortingMidHandSettlesItOnTheSpotAndPaysOutTheStacks() {
      Table table = new Table(2)
          .deal("2c 7d 9h Js 3c", "As Ad", "Ks Kd")
          .raiseTo(0, 100);

      Map<Long, Long> payouts = table.room.abortMatch();

      // The unmatched 90 went back; the 20 in the middle went to the aces.
      assertThat(payouts).isEqualTo(Map.of(1L, 510L, 2L, 490L));
      assertThat(table.room.status()).isEqualTo(RoomStatus.WAITING);
      assertThat(table.room.matchKey()).isNull();
      assertThat(table.snapshot().finalStandings()).isNull();
    }

    @Test
    void abortingBetweenHandsPaysTheStacksAsTheyStand() {
      Table table = new Table(2).deal("").fold(0);
      assertThat(table.room.abortMatch()).isEqualTo(Map.of(1L, 495L, 2L, 505L));
    }

    @Test
    void abortingAWaitingRoomPaysNothing() {
      GameRoom room = new GameRoom("ROOM01", "Table", 3, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      assertThat(room.abortMatch()).isEmpty();
    }

    @Test
    void botsAreNotPaidOut() {
      GameRoom room = new GameRoom("ROOM01", "Table", 3, 5, 10, NOW);
      room.addHuman(1, "jade", 1000, true);
      room.addBot(1000);
      room.startMatch(NOW, "key");
      room.startHand(new Random(3));
      assertThat(room.abortMatch()).containsOnlyKeys(1L);
    }
  }
}
