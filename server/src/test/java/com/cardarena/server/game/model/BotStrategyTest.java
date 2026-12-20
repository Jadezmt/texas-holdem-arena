package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.cardarena.engine.card.Card;
import com.cardarena.server.game.model.BotStrategy.Decision;
import com.cardarena.server.game.model.BotStrategy.Spot;
import com.cardarena.server.support.Cards;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BotStrategyTest {

  private static final int BB = 10;

  /** Unraised pot before the flop, bot on the button facing the big blind. */
  private static Spot preflop(String hole) {
    return new Spot(Cards.of(hole), List.of(), 2, 15, BB, 0, 500, BB, true, 2 * BB, 500, BB);
  }

  /** Facing a raise to {@code raiseTo} before the flop. */
  private static Spot facingRaise(String hole, int raiseTo) {
    return new Spot(Cards.of(hole), List.of(), 2, 15 + raiseTo, raiseTo, 0, 500, raiseTo, true,
        2 * raiseTo - BB, 500, BB);
  }

  /** After the flop with a pot of 100: checked to the bot, or facing {@code toCall}. */
  private static Spot postflop(String hole, String board, int toCall) {
    return new Spot(Cards.of(hole), Cards.of(board), 1, 100 + toCall, toCall, 0, 400, toCall,
        true, Math.max(BB, 2 * toCall), 400, BB);
  }

  private static int count(Spot spot, ActionType type) {
    int n = 0;
    for (int seed = 0; seed < 200; seed++) {
      if (BotStrategy.decide(spot, new Random(seed)).type() == type) {
        n++;
      }
    }
    return n;
  }

  @ParameterizedTest(name = "{0} scores {1}")
  @CsvSource({
      "As Ad, 20", "Ks Kd, 16", "Qs Qd, 14", "Js Jd, 12", "Ts Td, 10", "7s 7d, 7", "2s 2d, 5",
      "As Ks, 12", "As Kd, 10", "As Qs, 11", "Ts 9s, 8", "Js Ts, 9", "As 2d, 5", "7s 2d, -1", "5s 4s, 6",
  })
  void theChenFormulaRatesStartingHands(String hole, int expected) {
    List<Card> cards = Cards.of(hole);
    assertThat(BotStrategy.chenScore(cards.get(0), cards.get(1))).isEqualTo(expected);
    assertThat(BotStrategy.chenScore(cards.get(1), cards.get(0))).isEqualTo(expected);
  }

  @Test
  void equityOfPocketAcesAgainstOneRandomHandIsAboutEightyFivePercent() {
    double equity = BotStrategy.equity(Cards.of("As Ad"), List.of(), 1, 20_000, new Random(1));
    assertThat(equity).isCloseTo(0.85, within(0.02));
  }

  @Test
  void equityFallsAsOpponentsAreAdded() {
    double one = BotStrategy.equity(Cards.of("As Ad"), List.of(), 1, 5_000, new Random(1));
    double five = BotStrategy.equity(Cards.of("As Ad"), List.of(), 5, 5_000, new Random(1));
    assertThat(five).isLessThan(one).isCloseTo(0.49, within(0.04));
  }

  @Test
  void theNutsOnTheRiverAlwaysWinAndADeadHandNeverDoes() {
    assertThat(BotStrategy.equity(Cards.of("As Ks"), Cards.of("Qs Js Ts 2d 3c"), 3, 500,
        new Random(1))).isEqualTo(1.0);
    // The board is a royal flush: everyone ties whatever they hold.
    assertThat(BotStrategy.equity(Cards.of("2c 3d"), Cards.of("As Ks Qs Js Ts"), 1, 500,
        new Random(1))).isEqualTo(0.5);
    // Seven-deuce on a king-high board that pairs nothing loses nearly always.
    assertThat(BotStrategy.equity(Cards.of("7c 2d"), Cards.of("As Ks Qs Jh 9h"), 2, 2_000,
        new Random(1))).isLessThan(0.05);
  }

  @Test
  void aBotWithNoOpponentsHasNothingToFear() {
    assertThat(BotStrategy.equity(Cards.of("7c 2d"), List.of(), 0, 10, new Random(1)))
        .isEqualTo(1.0);
  }

  @Test
  void theSameSeedGivesTheSameDecision() {
    Spot spot = postflop("As Kd", "Ah 7c 2d", 40);
    for (int seed = 0; seed < 20; seed++) {
      assertThat(BotStrategy.decide(spot, new Random(seed)))
          .isEqualTo(BotStrategy.decide(spot, new Random(seed)));
    }
  }

  @Test
  void premiumHandsUsuallyRaiseBeforeTheFlopAndNeverFold() {
    Spot spot = preflop("As Ad");
    assertThat(count(spot, ActionType.RAISE)).isGreaterThan(140);
    assertThat(count(spot, ActionType.FOLD)).isZero();
    for (int seed = 0; seed < 50; seed++) {
      Decision decision = BotStrategy.decide(spot, new Random(seed));
      if (decision.type() == ActionType.RAISE) {
        assertThat(decision.amount()).isBetween(25, 35);
      }
    }
  }

  @Test
  void rubbishIsFoldedBeforeTheFlopWhenItCostsChips() {
    assertThat(count(preflop("7s 2d"), ActionType.FOLD)).isEqualTo(200);
    assertThat(count(facingRaise("9s 4d", 30), ActionType.FOLD)).isEqualTo(200);
  }

  @Test
  void aBotNeverFoldsWhenItCanCheck() {
    Spot bigBlindOption = new Spot(Cards.of("7s 2d"), List.of(), 2, 30, 0, BB, 490, BB, true,
        2 * BB, 500, BB);
    assertThat(count(bigBlindOption, ActionType.FOLD)).isZero();
    assertThat(count(postflop("7s 2d", "Ah Kc Qd", 0), ActionType.FOLD)).isZero();
  }

  @Test
  void acesReraiseAndMiddlingHandsGiveUpAgainstABigRaise() {
    assertThat(count(facingRaise("As Ad", 30), ActionType.RAISE)).isGreaterThan(110);
    assertThat(count(facingRaise("As Ad", 30), ActionType.FOLD)).isZero();
    assertThat(count(facingRaise("8s 7s", 300), ActionType.FOLD)).isEqualTo(200);
    assertThat(count(facingRaise("8s 7s", 30), ActionType.CALL)).isEqualTo(200);
  }

  @Test
  void aMonsterAfterTheFlopBetsOrRaisesAndNeverFolds() {
    Spot checkedTo = postflop("As Ad", "Ah 7c 2d", 0);
    assertThat(count(checkedTo, ActionType.RAISE)).isGreaterThan(140);
    Spot facingBet = postflop("As Ad", "Ah 7c 2d", 50);
    assertThat(count(facingBet, ActionType.FOLD)).isZero();
    assertThat(count(facingBet, ActionType.RAISE)).isGreaterThan(90);
  }

  @Test
  void airIsMostlyFoldedToABetAndMostlyCheckedOtherwise() {
    assertThat(count(postflop("7s 2d", "Ah Kc Qd", 100), ActionType.FOLD)).isGreaterThan(170);
    assertThat(count(postflop("7s 2d", "Ah Kc Qd", 0), ActionType.CHECK)).isGreaterThan(160);
  }

  @Test
  void aDecentHandCallsAGoodPrice() {
    // Top pair facing a small bet into a big pot.
    assertThat(count(postflop("Ks Qd", "Kh 7c 2d", 20), ActionType.FOLD)).isZero();
  }

  @Test
  void whenRaisingIsNotAllowedAStrongHandJustCalls() {
    Spot spot = new Spot(Cards.of("As Ad"), Cards.of("Ah 7c 2d"), 1, 300, 100, 0, 100, 200,
        false, 100, 100, BB);
    assertThat(count(spot, ActionType.CALL)).isEqualTo(200);
  }

  /** Heads-up before the flop, the opponent has pushed all 500 chips in over the blinds. */
  private static Spot facingShove(String hole, int pressure) {
    return new Spot(Cards.of(hole), List.of(), 1, 515, 490, BB, 490, 500, false, 500, 500, BB,
        1, pressure);
  }

  @ParameterizedTest(name = "{0} calls a shove")
  @CsvSource({"As Qd", "9s 9d", "Kh Qh", "Ac Jc", "As Kd", "Ts Td"})
  void aStrongHandCallsAnAllInInsteadOfAlwaysFolding(String hole) {
    assertThat(count(facingShove(hole, 0), ActionType.CALL)).isGreaterThan(190);
  }

  @ParameterizedTest(name = "{0} folds to a shove")
  @CsvSource({"7s 2d", "9c 4d", "8h 3s", "Jd 5c"})
  void aWeakHandStillFoldsToAnAllIn(String hole) {
    assertThat(count(facingShove(hole, 0), ActionType.FOLD)).isGreaterThan(190);
    assertThat(count(facingShove(hole, 5), ActionType.FOLD)).isGreaterThan(150);
  }

  @Test
  void aPlayerWhoKeepsShovingGetsCalledWithMiddlingHands() {
    String middling = "Kc 7d";
    int callsAtFirst = count(facingShove(middling, 0), ActionType.CALL);
    int callsAfterThreeShoves = count(facingShove(middling, 3), ActionType.CALL);

    assertThat(callsAtFirst).as("respects a first shove").isLessThan(80);
    assertThat(callsAfterThreeShoves).as("stops believing a habitual shover").isGreaterThan(150);
  }

  @Test
  void aShoveIntoSeveralPlayersIsJudgedAgainstTheOnesAlreadyIn() {
    // Three opponents are still in the hand, but only the shover has put the money in.
    Spot spot = new Spot(Cards.of("As Qd"), List.of(), 3, 515, 490, BB, 490, 500, false, 500,
        500, BB, 1, 0);
    assertThat(count(spot, ActionType.CALL)).isGreaterThan(190);
  }

  @Test
  void raisesAlwaysFitTheLegalRange() {
    Random random = new Random(7);
    String[] holes = {"As Ad", "Ks Qs", "9h 8h", "7s 2c", "Jc Jh", "Ac 5c"};
    String[] boards = {"", "Ah 7c 2d", "Ah 7c 2d 9s", "Kh Qc Jd 9s 2h"};
    for (int i = 0; i < 3_000; i++) {
      int stack = 1 + random.nextInt(600);
      int currentBet = random.nextInt(4) == 0 ? 0 : BB * (1 + random.nextInt(20));
      int bet = currentBet == 0 ? 0 : random.nextInt(currentBet);
      int owed = currentBet - bet;
      int max = bet + stack;
      boolean canRaise = stack > owed && random.nextInt(5) != 0;
      Spot spot = new Spot(Cards.of(holes[random.nextInt(holes.length)]),
          Cards.of(boards[random.nextInt(boards.length)]), 1 + random.nextInt(5),
          currentBet * 2 + 15, Math.min(owed, stack), bet, stack, currentBet, canRaise,
          Math.min(currentBet + BB, max), max, BB);
      Decision decision = BotStrategy.decide(spot, random);
      switch (decision.type()) {
        case RAISE -> {
          assertThat(spot.canRaise()).isTrue();
          assertThat(decision.amount()).isBetween(spot.minRaiseTo(), spot.maxRaiseTo());
        }
        case CHECK -> assertThat(spot.toCall()).isZero();
        case CALL, FOLD -> assertThat(spot.toCall()).isPositive();
        default -> throw new AssertionError("Unexpected action " + decision.type());
      }
    }
  }
}
