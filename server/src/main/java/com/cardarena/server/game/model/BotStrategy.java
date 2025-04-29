package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.CardRank;
import com.cardarena.engine.card.Deck;
import com.cardarena.engine.hand.HandEvaluator;
import java.util.List;
import java.util.Random;

/**
 * How a bot plays a turn.
 *
 * <p>Bots are meant to be believable opponents, not strong ones. Before the flop a bot rates
 * its two cards with the Chen formula - a pencil-and-paper point count for starting hands -
 * and plays tighter the more it would cost. After the flop it estimates its <em>equity</em>,
 * the share of the pot it would win on average, by dealing out the unseen cards a couple of
 * hundred times against random opposing hands, and compares that with the <em>pot odds</em>
 * it is being offered. A little randomness on top - a slow-played monster here, a bluff
 * there - keeps a bet from always meaning the same thing.
 *
 * <p>Everything random comes from the {@link Random} passed in, so a seeded one makes a
 * bot's play reproducible.
 */
public final class BotStrategy {

  /** Random deals played out to estimate equity. Runs inside the room lock: keep it cheap. */
  static final int EQUITY_SAMPLES = 200;
  /** Deals played out when the decision is for a large part of the stack: worth more care. */
  static final int BIG_CALL_SAMPLES = 400;
  /**
   * How much better than break-even a hand must be to call a big bet from a player who has
   * not been shoving: a big bet usually means a better-than-random hand.
   */
  static final double RESPECT = 0.09;
  /** How much of that respect each earlier shove by the bettor takes away. */
  static final double RESPECT_LOST_PER_SHOVE = 0.03;
  /** However often someone shoves, a call still needs a small edge. */
  static final double MIN_RESPECT = 0.02;

  private static final List<Card> FULL_DECK = new Deck().deal(Deck.SIZE);

  private BotStrategy() {
  }

  /**
   * The situation a bot is deciding in.
   *
   * @param opponents  seats still contesting the pot, not counting the bot
   * @param pot        every chip in the middle, current bets included
   * @param toCall     chips the bot must add to stay in; 0 if it may check
   * @param bet        chips the bot has already put in on this street
   * @param stack      chips the bot has left
   * @param currentBet the highest bet on this street
   * @param canRaise   whether a bet or raise is allowed at all
   * @param minRaiseTo smallest legal total bet when raising
   * @param maxRaiseTo the bot's all-in
   * @param facing     opponents who have already put in the bet the bot must call (at
   *                   least 1); the others still in may well fold
   * @param pressure   in how many earlier hands of the match the player setting the price
   *                   moved all-in; a habitual shover gets called with weaker hands
   */
  public record Spot(
      List<Card> hole,
      List<Card> board,
      int opponents,
      int pot,
      int toCall,
      int bet,
      int stack,
      int currentBet,
      boolean canRaise,
      int minRaiseTo,
      int maxRaiseTo,
      int bigBlind,
      int facing,
      int pressure) {

    /** A spot against one bettor with no history of shoving. */
    public Spot(List<Card> hole, List<Card> board, int opponents, int pot, int toCall, int bet,
        int stack, int currentBet, boolean canRaise, int minRaiseTo, int maxRaiseTo,
        int bigBlind) {
      this(hole, board, opponents, pot, toCall, bet, stack, currentBet, canRaise, minRaiseTo,
          maxRaiseTo, bigBlind, 1, 0);
    }
  }

  /**
   * @param type   FOLD, CHECK, CALL or RAISE
   * @param amount for a RAISE, the total street bet to raise to; otherwise 0
   */
  public record Decision(ActionType type, int amount) {
  }

  /** Decides one turn. The result is always legal for the given spot. */
  public static Decision decide(Spot spot, Random random) {
    return spot.board().isEmpty() ? preflop(spot, random) : postflop(spot, random);
  }

  // --- Before the flop -------------------------------------------------------------------

  private static Decision preflop(Spot spot, Random random) {
    int score = chenScore(spot.hole().get(0), spot.hole().get(1));
    int bb = spot.bigBlind();
    boolean raised = spot.currentBet() > bb;
    int roll = random.nextInt(100);

    if (!raised) {
      int open = bb * (5 + random.nextInt(3)) / 2; // 2.5 to 3.5 big blinds
      if (score >= 9) {
        return roll < 85 ? raiseTo(spot, open, true) : callOrCheck(spot);
      }
      if (score >= 7) {
        return roll < 45 ? raiseTo(spot, open, false) : callOrCheck(spot);
      }
      if (score >= 5) {
        return roll < 8 ? raiseTo(spot, open, false) : callOrCheck(spot);
      }
      if (spot.toCall() == 0) {
        return roll < 4 ? raiseTo(spot, open, false) : check();
      }
      // Weak cards: complete a cheap small blind now and then, otherwise let them go.
      boolean cheap = spot.toCall() <= bb / 2;
      return cheap && score >= 3 && roll < 65 ? callOrCheck(spot) : foldOrCheck(spot);
    }

    int reraise = spot.currentBet() * 3;
    if (score >= 12) {
      return roll < 70 ? raiseTo(spot, reraise, true) : callOrCheck(spot);
    }
    if (isBigCall(spot)) {
      // A shove, or close to one. Point counts are no use here: what matters is whether
      // the hand wins often enough at showdown to be worth the price.
      return standOrFold(spot, random);
    }
    if (score >= 10) {
      return roll < 20 ? raiseTo(spot, reraise, false) : callOrCheck(spot);
    }
    if (score >= 7) {
      boolean affordable = spot.toCall() <= 4 * bb || spot.toCall() <= spot.stack() / 10;
      return affordable ? callOrCheck(spot) : foldOrCheck(spot);
    }
    if (score >= 5) {
      return spot.toCall() <= 2 * bb && roll < 50 ? callOrCheck(spot) : foldOrCheck(spot);
    }
    return foldOrCheck(spot);
  }

  /** Whether calling would cost a large part of the bot's stack. */
  private static boolean isBigCall(Spot spot) {
    return spot.toCall() > spot.stack() * 2 / 5 || spot.toCall() >= 15 * spot.bigBlind();
  }

  /**
   * Faces a bet for a large part of the stack before the flop: calls when the hand's
   * equity against the players already in beats the pot odds by enough, and folds
   * otherwise. "Enough" shrinks every time the bettor has shoved before, so pushing all-in
   * hand after hand stops working.
   */
  private static Decision standOrFold(Spot spot, Random random) {
    double equity = equity(spot.hole(), spot.board(), spot.facing(), BIG_CALL_SAMPLES, random);
    double potOdds = spot.toCall() / (double) (spot.pot() + spot.toCall());
    return equity >= potOdds + respect(spot) ? callOrCheck(spot) : foldOrCheck(spot);
  }

  /** The edge over break-even a bot wants before calling this bettor's big bets. */
  private static double respect(Spot spot) {
    return Math.max(MIN_RESPECT, RESPECT - RESPECT_LOST_PER_SHOVE * spot.pressure());
  }

  /**
   * The Chen formula: points for the higher card, doubled for a pair, a bonus for suited
   * cards and a penalty for the gap between the two. Roughly, 10+ is a premium hand, 7-9
   * a good one and anything under 5 is best left alone.
   */
  static int chenScore(Card first, Card second) {
    int high = Math.max(first.rank().getRankValue(), second.rank().getRankValue());
    int low = Math.min(first.rank().getRankValue(), second.rank().getRankValue());
    double points = switch (high) {
      case 14 -> 10;
      case 13 -> 8;
      case 12 -> 7;
      case 11 -> 6;
      default -> high / 2.0;
    };
    if (high == low) {
      return (int) Math.max(5, points * 2);
    }
    if (first.suit() == second.suit()) {
      points += 2;
    }
    int gap = high - low - 1;
    points -= switch (gap) {
      case 0 -> 0;
      case 1 -> 1;
      case 2 -> 2;
      case 3 -> 4;
      default -> 5;
    };
    if (gap <= 1 && high < CardRank.QUEEN.getRankValue()) {
      points += 1; // low connectors can still make a straight both ways
    }
    return (int) Math.ceil(points);
  }

  // --- After the flop --------------------------------------------------------------------

  private static Decision postflop(Spot spot, Random random) {
    double equity = equity(spot.hole(), spot.board(), spot.opponents(), EQUITY_SAMPLES, random);
    int roll = random.nextInt(100);
    int pot = spot.pot();

    if (spot.toCall() == 0) {
      if (equity >= 0.70) {
        // Usually bet a strong hand for value; sometimes check it to set a trap.
        return roll < 85 ? bet(spot, pot * (55 + random.nextInt(26)) / 100, true) : check();
      }
      if (equity >= 0.50) {
        return roll < 45 ? bet(spot, pot / 2, false) : check();
      }
      // A stab at a pot nobody seems to want - only against one or two opponents.
      return spot.opponents() <= 2 && roll < 10 ? bet(spot, pot / 2, false) : check();
    }

    double potOdds = spot.toCall() / (double) (pot + spot.toCall());
    if (equity >= 0.80) {
      int raise = spot.currentBet() + (pot + spot.toCall()) * 3 / 4;
      return roll < 60 ? raiseTo(spot, raise, true) : callOrCheck(spot);
    }
    if (equity >= 0.60) {
      int raise = spot.currentBet() + (pot + spot.toCall()) / 2;
      return roll < 15 ? raiseTo(spot, raise, false) : callOrCheck(spot);
    }
    double respect = respect(spot);
    if (equity >= potOdds + respect) {
      // Getting the right price - but not for half the stack on a coin flip or worse,
      // unless the bettor has been shoving so often that a coin flip is a bargain.
      boolean stackAtRisk = spot.toCall() >= spot.stack() / 2;
      double needed = 0.50 - (RESPECT - respect);
      return stackAtRisk && equity < needed ? foldOrCheck(spot) : callOrCheck(spot);
    }
    if (equity >= 0.30 && roll < 6) {
      return raiseTo(spot, spot.minRaiseTo(), false); // a semi-bluff
    }
    return foldOrCheck(spot);
  }

  /**
   * Estimates the share of the pot a hand wins against {@code opponents} random hands, by
   * dealing the unseen cards {@code samples} times. A tie counts as its share of the pot.
   */
  static double equity(List<Card> hole, List<Card> board, int opponents, int samples,
      Random random) {
    if (opponents <= 0) {
      return 1.0;
    }
    Card[] unseen = new Card[Deck.SIZE - hole.size() - board.size()];
    int n = 0;
    for (Card card : FULL_DECK) {
      if (!hole.contains(card) && !board.contains(card)) {
        unseen[n++] = card;
      }
    }
    int boardSize = board.size();
    int toCome = 5 - boardSize;
    int drawn = toCome + opponents * GameRoom.HOLE_CARDS;
    Card[] mine = new Card[HandEvaluator.MAX_CARDS];
    Card[] theirs = new Card[HandEvaluator.MAX_CARDS];
    for (int i = 0; i < boardSize; i++) {
      mine[i] = board.get(i);
      theirs[i] = board.get(i);
    }
    mine[5] = hole.get(0);
    mine[6] = hole.get(1);

    double won = 0;
    for (int sample = 0; sample < samples; sample++) {
      // A partial Fisher-Yates shuffle: only the cards this deal needs are drawn.
      for (int i = 0; i < drawn; i++) {
        int j = i + random.nextInt(unseen.length - i);
        Card swap = unseen[i];
        unseen[i] = unseen[j];
        unseen[j] = swap;
      }
      for (int i = 0; i < toCome; i++) {
        mine[boardSize + i] = unseen[i];
        theirs[boardSize + i] = unseen[i];
      }
      int myScore = HandEvaluator.score(mine, HandEvaluator.MAX_CARDS);
      int tied = 0;
      boolean beaten = false;
      for (int opponent = 0; opponent < opponents && !beaten; opponent++) {
        theirs[5] = unseen[toCome + opponent * 2];
        theirs[6] = unseen[toCome + opponent * 2 + 1];
        int theirScore = HandEvaluator.score(theirs, HandEvaluator.MAX_CARDS);
        if (theirScore > myScore) {
          beaten = true;
        } else if (theirScore == myScore) {
          tied++;
        }
      }
      if (!beaten) {
        won += 1.0 / (tied + 1);
      }
    }
    return won / samples;
  }

  // --- Turning an intention into a legal action ------------------------------------------

  private static Decision check() {
    return new Decision(ActionType.CHECK, 0);
  }

  private static Decision callOrCheck(Spot spot) {
    return spot.toCall() == 0 ? check() : new Decision(ActionType.CALL, 0);
  }

  private static Decision foldOrCheck(Spot spot) {
    return spot.toCall() == 0 ? check() : new Decision(ActionType.FOLD, 0);
  }

  /** Opens the betting for about {@code size} chips on top of what is already matched. */
  private static Decision bet(Spot spot, int size, boolean committed) {
    return raiseTo(spot, spot.currentBet() + Math.max(size, spot.bigBlind()), committed);
  }

  /**
   * Raises to about {@code target}, fitted into the legal range. When the fitted raise
   * would put most of the stack in, a bot that is {@code committed} to the hand simply moves
   * all-in, and one that is not just calls instead.
   */
  private static Decision raiseTo(Spot spot, int target, boolean committed) {
    if (!spot.canRaise()) {
      return callOrCheck(spot);
    }
    int amount = Math.max(spot.minRaiseTo(), Math.min(target, spot.maxRaiseTo()));
    if (amount * 10L >= spot.maxRaiseTo() * 6L) {
      if (!committed) {
        return callOrCheck(spot);
      }
      amount = spot.maxRaiseTo();
    }
    return new Decision(ActionType.RAISE, amount);
  }
}
