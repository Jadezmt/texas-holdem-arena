package com.cardarena.engine.hand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.exception.EmptyHandException;
import com.cardarena.engine.exception.InvalidCardsCountException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HandEvaluatorTest {

  private static Hand hand(String cards) {
    return HandEvaluator.evaluate(Cards.of(cards));
  }

  private static void assertHand(String dealt, HandRank rank, String bestFive) {
    Hand hand = hand(dealt);
    assertEquals(rank, hand.rank(), dealt);
    assertEquals(Cards.of(bestFive), hand.cards(), dealt);
  }

  @Nested
  class Categories {

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
        "As Kd 9h 7c 3s,     HIGH_CARD",
        "As Ad 9h 7c 3s,     PAIR",
        "As Ad 9h 9c 3s,     TWO_PAIR",
        "As Ad Ah 9c 3s,     THREE_OF_A_KIND",
        "9s 8d 7h 6c 5s,     STRAIGHT",
        "As Js 9s 7s 3s,     FLUSH",
        "As Ad Ah 9c 9s,     FULL_HOUSE",
        "As Ad Ah Ac 3s,     FOUR_OF_A_KIND",
        "9s 8s 7s 6s 5s,     STRAIGHT_FLUSH",
        "As Ks Qs Js Ts,     ROYAL_FLUSH",
    })
    void fiveCardsAreClassified(String cards, HandRank expected) {
      assertEquals(expected, hand(cards).rank());
    }

    @Test
    void categoriesRankInTheStandardOrder() {
      List<Hand> weakestFirst = List.of(
          hand("As Kd 9h 7c 3s"), hand("2s 2d 9h 7c 3s"), hand("3s 3d 2h 2c 4s"),
          hand("2s 2d 2h 9c 3s"), hand("5s 4d 3h 2c As"), hand("7s 5s 4s 3s 2s"),
          hand("2s 2d 2h 3c 3s"), hand("2s 2d 2h 2c 3s"), hand("5s 4s 3s 2s As"),
          hand("As Ks Qs Js Ts"));
      for (int i = 1; i < weakestFirst.size(); i++) {
        assertTrue(weakestFirst.get(i).compareTo(weakestFirst.get(i - 1)) > 0,
            weakestFirst.get(i) + " should beat " + weakestFirst.get(i - 1));
      }
    }
  }

  @Nested
  class BestFiveOfSeven {

    @Test
    void highCardKeepsTheFiveHighest() {
      assertHand("2c 9d Ks 4h 7s Jd 3c", HandRank.HIGH_CARD, "Ks Jd 9d 7s 4h");
    }

    @Test
    void aPairReadsPairFirstThenKickers() {
      assertHand("9c 9d Ks 4h 7s Jd 3c", HandRank.PAIR, "9c 9d Ks Jd 7s");
    }

    @Test
    void threePairsUseTheTwoHighestAndTheBestKicker() {
      // The spare pair of fours loses its place to the ace kicker.
      assertHand("Kc Kd 9s 9h 4s 4d Ac", HandRank.TWO_PAIR, "Kc Kd 9h 9s Ac");
      // With no higher card around, one card of the third pair is the kicker.
      assertHand("Kc Kd 9s 9h 4s 4d 2c", HandRank.TWO_PAIR, "Kc Kd 9h 9s 4d");
    }

    @Test
    void tripsReadTripsFirstThenTwoKickers() {
      assertHand("7c 7d 7s Kh 2s Jd 3c", HandRank.THREE_OF_A_KIND, "7c 7d 7s Kh Jd");
    }

    @Test
    void aStraightIsFoundAmongSevenCards() {
      assertHand("9c 8d 7s 6h 5s Kd Kc", HandRank.STRAIGHT, "9c 8d 7s 6h 5s");
    }

    @Test
    void theHighestOfOverlappingStraightsWins() {
      assertHand("4c 5d 6s 7h 8s 9d Tc", HandRank.STRAIGHT, "Tc 9d 8s 7h 6s");
    }

    @Test
    void aPairedRankDoesNotBreakAStraight() {
      assertEquals(HandRank.STRAIGHT, hand("9c 9d 8d 7s 6h 5s 2c").rank());
    }

    @Test
    void theWheelIsAFiveHighStraightThatReadsFiveToAce() {
      assertHand("Ac 2d 3s 4h 5s Kd Kc", HandRank.STRAIGHT, "5s 4h 3s 2d Ac");
    }

    @Test
    void broadwayIsTheBestStraight() {
      assertHand("Ac Kd Qs Jh Ts 2d 2c", HandRank.STRAIGHT, "Ac Kd Qs Jh Ts");
      assertTrue(hand("Ac Kd Qs Jh Ts").compareTo(hand("Kd Qs Jh Ts 9c")) > 0);
    }

    @Test
    void theWheelLosesToASixHighStraight() {
      assertTrue(hand("6c 5d 4s 3h 2s").compareTo(hand("5d 4s 3h 2s Ac")) > 0);
    }

    @Test
    void aceDoesNotWrapAround() {
      assertEquals(HandRank.HIGH_CARD, hand("Qc Kd As 2h 3s").rank());
    }

    @Test
    void aFlushKeepsTheFiveHighestOfItsSuit() {
      assertHand("2s 9s Ks 4s 7s Js Ad", HandRank.FLUSH, "Ks Js 9s 7s 4s");
    }

    @Test
    void aFlushBeatsAStraightMadeFromTheSameCards() {
      assertEquals(HandRank.FLUSH, hand("9s 8s 7s 6d 5s 2s Kd").rank());
    }

    @Test
    void aStraightFlushNeedsTheStraightInTheFlushSuit() {
      // Five spades and a straight, but the straight needs the six of diamonds.
      assertHand("9s 8s 7s 6d 5s 2s Ks", HandRank.FLUSH, "Ks 9s 8s 7s 5s");
      assertHand("9s 8s 7s 6s 5s 2d Kd", HandRank.STRAIGHT_FLUSH, "9s 8s 7s 6s 5s");
    }

    @Test
    void aStraightFlushIsFoundBelowAHigherOffSuitStraightCard() {
      // T-high straight exists, but the straight flush is only 9-high.
      assertHand("Td 9s 8s 7s 6s 5s 2d", HandRank.STRAIGHT_FLUSH, "9s 8s 7s 6s 5s");
    }

    @Test
    void theSteelWheelIsTheLowestStraightFlush() {
      assertHand("As 2s 3s 4s 5s Kd Kc", HandRank.STRAIGHT_FLUSH, "5s 4s 3s 2s As");
      assertTrue(hand("6s 5s 4s 3s 2s").compareTo(hand("5s 4s 3s 2s As")) > 0);
    }

    @Test
    void aRoyalFlushIsNamed() {
      assertHand("As Ks Qs Js Ts 9s 8s", HandRank.ROYAL_FLUSH, "As Ks Qs Js Ts");
    }

    @Test
    void twoThreeOfAKindsMakeAFullHouseOfTheHigherOverTheLower() {
      assertHand("7c 7d 7s Kc Kd Ks 2h", HandRank.FULL_HOUSE, "Kc Kd Ks 7c 7d");
    }

    @Test
    void aFullHouseUsesTheHighestAvailablePair() {
      assertHand("7c 7d 7s Kc Kd 2s 2h", HandRank.FULL_HOUSE, "7c 7d 7s Kc Kd");
      assertHand("7c 7d 7s 3c 3d Ks Kh", HandRank.FULL_HOUSE, "7c 7d 7s Kh Ks");
    }

    @Test
    void fourOfAKindTakesTheBestKickerEvenFromAPairOrTrips() {
      assertHand("7c 7d 7s 7h Kd Ks Kh", HandRank.FOUR_OF_A_KIND, "7c 7d 7h 7s Kd");
      assertHand("7c 7d 7s 7h 2d 3s Ah", HandRank.FOUR_OF_A_KIND, "7c 7d 7h 7s Ah");
    }

    @Test
    void sixCardsWorkToo() {
      assertHand("9c 9d Ks 4h 7s Jd", HandRank.PAIR, "9c 9d Ks Jd 7s");
    }
  }

  @Nested
  class TieBreaks {

    private void assertBeats(String better, String worse) {
      assertTrue(hand(better).compareTo(hand(worse)) > 0, better + " should beat " + worse);
      assertTrue(hand(worse).compareTo(hand(better)) < 0, worse + " should lose to " + better);
    }

    @Test
    void highCardsCompareCardByCard() {
      assertBeats("As Kd 9h 7c 3s", "As Kd 9h 7c 2s");
      assertBeats("As Kd 9h 7c 3s", "As Qd Jh Tc 9s");
    }

    @Test
    void pairsCompareThePairBeforeTheKickers() {
      assertBeats("3s 3d 4h 5c 7s", "2s 2d Ah Kc Qs");
      assertBeats("9s 9d Ah Kc 5s", "9h 9c Ad Ks 4s");
    }

    @Test
    void twoPairsCompareHighPairThenLowPairThenKicker() {
      assertBeats("As Ad 2h 2c 3s", "Ks Kd Qh Qc Js");
      assertBeats("As Ad 3h 3c 4s", "Ah Ac 2h 2c Ks");
      assertBeats("As Ad 3h 3c Ks", "Ah Ac 3d 3s Qs");
    }

    @Test
    void tripsCompareTheTripsThenKickers() {
      assertBeats("3s 3d 3h 4c 5s", "2s 2d 2h Ac Ks");
      assertBeats("3s 3d 3h Ac Ks", "3s 3d 3h Ac Qs");
    }

    @Test
    void flushesCompareCardByCard() {
      assertBeats("As Js 9s 7s 3s", "Ad Jd 9d 7d 2d");
      assertBeats("As Js 9s 7s 3s", "Kd Qd Jd 9d 8d");
    }

    @Test
    void fullHousesCompareTheTripsFirst() {
      assertBeats("3s 3d 3h 2c 2s", "2s 2d 2h Ac As");
      assertBeats("3s 3d 3h Ac As", "3s 3d 3h Kc Ks");
    }

    @Test
    void fourOfAKindComparesQuadsThenKicker() {
      assertBeats("3s 3d 3h 3c 2s", "2s 2d 2h 2c As");
      assertBeats("3s 3d 3h 3c As", "3s 3d 3h 3c Ks");
    }

    @Test
    void suitsNeverBreakATie() {
      assertEquals(0, hand("As Kd 9h 7c 3s").compareTo(hand("Ad Kh 9c 7s 3d")));
      assertEquals(0, hand("As Js 9s 7s 3s").compareTo(hand("Ad Jd 9d 7d 3d")));
      assertEquals(0, hand("9s 8s 7s 6s 5s").compareTo(hand("9d 8d 7d 6d 5d")));
    }

    @Test
    void whenTheBoardPlaysEveryoneTies() {
      String board = "As Ks Qs Js Ts";
      Hand first = hand(board + " 2d 3d");
      Hand second = hand(board + " 9h 9c");
      assertEquals(0, first.compareTo(second));
      assertEquals(first.cards(), second.cards());
    }

    @Test
    void aSixthBoardCardDoesNotCountAsAKicker() {
      // Both players play the board's pair with A-K-Q; their own low cards are irrelevant.
      String board = "7s 7d Ah Kc Qs";
      assertEquals(0, hand(board + " 2d 3d").compareTo(hand(board + " 4h 5c")));
      // A hole card only matters once it is higher than a kicker already on the board.
      assertBeats("7s 7d Ah Kc 9s Jd 2c", "7s 7d Ah Kc 9s 2d 3d");
    }
  }

  @Nested
  class Validation {

    @Test
    void emptyOrMissingCardsAreRejected() {
      assertThrows(EmptyHandException.class, () -> HandEvaluator.evaluate(null));
      assertThrows(EmptyHandException.class, () -> HandEvaluator.evaluate(List.of()));
    }

    @Test
    void fewerThanFiveOrMoreThanSevenCardsAreRejected() {
      assertThrows(InvalidCardsCountException.class,
          () -> HandEvaluator.evaluate(Cards.of("As Kd 9h 7c")));
      assertThrows(InvalidCardsCountException.class,
          () -> HandEvaluator.evaluate(Cards.of("As Kd 9h 7c 3s 2d 4d 5d")));
    }

    @Test
    void aRepeatedCardIsRejected() {
      assertThrows(InvalidCardsCountException.class,
          () -> HandEvaluator.evaluate(Cards.of("As As 9h 7c 3s")));
    }

    @Test
    void theOrderOfTheCardsDoesNotMatter() {
      List<Card> cards = Cards.of("7c 7d 7s Kc Kd 2s 2h");
      Hand expected = HandEvaluator.evaluate(cards);
      Random random = new Random(7);
      for (int i = 0; i < 50; i++) {
        Collections.shuffle(cards, random);
        assertEquals(expected, HandEvaluator.evaluate(cards));
      }
    }

    @Test
    void theHandAlwaysHoldsFiveOfTheGivenCards() {
      List<Card> cards = Cards.of("7c 7d 7s Kc Kd 2s 2h");
      Hand hand = HandEvaluator.evaluate(cards);
      assertEquals(Hand.SIZE, hand.cards().size());
      assertTrue(cards.containsAll(hand.cards()));
      assertThrows(UnsupportedOperationException.class, () -> hand.cards().add(cards.get(0)));
    }
  }

  /**
   * The evaluator works from rank and suit summaries rather than trying combinations. This
   * checks it against the obvious, slow method on thousands of random deals.
   */
  @Nested
  class AgainstBruteForce {

    @Test
    void agreesWithTheBestOfAllTwentyOneFiveCardCombinations() {
      Random random = new Random(20260101);
      int[] seen = new int[HandRank.values().length];
      for (int deal = 0; deal < 20_000; deal++) {
        List<Card> seven = NaiveEvaluator.randomCards(random, 7);
        Hand fast = HandEvaluator.evaluate(seven);
        NaiveEvaluator.Result slow = NaiveEvaluator.bestOfSeven(seven);
        assertEquals(slow.rank(), fast.rank(), seven.toString());
        assertEquals(slow.tieBreakers(), NaiveEvaluator.classify(fast.cards()).tieBreakers(),
            seven.toString());
        seen[fast.rank().ordinal()]++;
      }
      // Sanity: the sample was varied enough to exercise the common categories.
      for (HandRank rank : List.of(HandRank.HIGH_CARD, HandRank.PAIR, HandRank.TWO_PAIR,
          HandRank.THREE_OF_A_KIND, HandRank.STRAIGHT, HandRank.FLUSH, HandRank.FULL_HOUSE,
          HandRank.FOUR_OF_A_KIND)) {
        assertTrue(seen[rank.ordinal()] > 0, "never dealt a " + rank);
      }
    }

    @Test
    void ordersRandomHandsExactlyLikeBruteForce() {
      Random random = new Random(99);
      for (int deal = 0; deal < 5_000; deal++) {
        List<Card> nine = NaiveEvaluator.randomCards(random, 9);
        List<Card> board = nine.subList(0, 5);
        List<Card> first = new ArrayList<>(board);
        first.addAll(nine.subList(5, 7));
        List<Card> second = new ArrayList<>(board);
        second.addAll(nine.subList(7, 9));
        int fast = Integer.signum(
            HandEvaluator.evaluate(first).compareTo(HandEvaluator.evaluate(second)));
        int slow = Integer.signum(
            NaiveEvaluator.bestOfSeven(first).compareTo(NaiveEvaluator.bestOfSeven(second)));
        assertEquals(slow, fast, first + " vs " + second);
      }
    }

    @Test
    void rareCategoriesAgreeToo() {
      // Random deals almost never produce these, so build them on purpose.
      Random random = new Random(5);
      for (int i = 0; i < 2_000; i++) {
        List<Card> seven = NaiveEvaluator.randomSuitedRun(random);
        Hand fast = HandEvaluator.evaluate(seven);
        NaiveEvaluator.Result slow = NaiveEvaluator.bestOfSeven(seven);
        assertEquals(slow.rank(), fast.rank(), seven.toString());
        assertEquals(slow.tieBreakers(), NaiveEvaluator.classify(fast.cards()).tieBreakers(),
            seven.toString());
      }
    }
  }
}
