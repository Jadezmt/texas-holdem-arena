package com.cardarena.engine.hand;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.CardSuit;
import com.cardarena.engine.exception.EmptyHandException;
import com.cardarena.engine.exception.InvalidCardsCountException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Finds the best five-card poker hand in five to seven cards. Stateless and thread-safe.
 *
 * <h2>How it works</h2>
 * Rather than trying all 21 five-card combinations of seven cards, the cards are read once
 * into two tiny summaries: a bit mask of the ranks present in each suit, and a count of
 * each rank. Every category can then be recognised directly - a flush is a suit mask with
 * five bits, a straight is five adjacent bits, pairs and trips are counts - and the result
 * is packed into one {@code int}:
 *
 * <pre>
 *   bits 20-23  category ({@link HandRank#strength()})
 *   bits  0-19  five 4-bit rank values, most significant first, unused ones zero
 * </pre>
 *
 * Comparing two hands is comparing two ints. {@link #score} allocates nothing, which is
 * what lets a bot estimate its chances by playing out a few hundred random deals.
 */
public final class HandEvaluator {

  /** Fewest cards a hand can be made from. */
  public static final int MIN_CARDS = Hand.SIZE;
  /** Most cards a hand is ever chosen from: two hole cards and five on the board. */
  public static final int MAX_CARDS = 7;

  private static final int ACE = 14;
  private static final int CATEGORY_SHIFT = 20;
  private static final CardSuit[] SUITS = CardSuit.values();

  private HandEvaluator() {
  }

  /**
   * The best hand in the given cards.
   *
   * @throws EmptyHandException         if {@code cards} is null or empty
   * @throws InvalidCardsCountException if there are not 5-7 cards, or any card repeats
   */
  public static Hand evaluate(Collection<Card> cards) {
    if (cards == null || cards.isEmpty()) {
      throw new EmptyHandException("A hand cannot be empty");
    }
    int n = cards.size();
    if (n < MIN_CARDS || n > MAX_CARDS) {
      throw new InvalidCardsCountException("A hand is made from " + MIN_CARDS + "-" + MAX_CARDS
          + " cards but got " + n);
    }
    Card[] array = cards.toArray(new Card[0]);
    for (int i = 0; i < n; i++) {
      for (int j = i + 1; j < n; j++) {
        if (array[i].equals(array[j])) {
          throw new InvalidCardsCountException("The same card appears twice: " + array[i]);
        }
      }
    }
    int score = score(array, n);
    return new Hand(rankOf(score), pickCards(array, n, score), score);
  }

  /**
   * The strength of the best hand in the first {@code count} cards of {@code cards}, as a
   * number: stronger hands score higher, tied hands score the same. Does not allocate and
   * does not validate - callers pass 5-7 distinct cards.
   */
  public static int score(Card[] cards, int count) {
    int clubs = 0;
    int diamonds = 0;
    int hearts = 0;
    int spades = 0;
    long counts = 0; // four bits per rank value
    for (int i = 0; i < count; i++) {
      Card card = cards[i];
      int value = card.rank().getRankValue();
      int bit = 1 << value;
      switch (card.suit()) {
        case CLUBS -> clubs |= bit;
        case DIAMONDS -> diamonds |= bit;
        case HEARTS -> hearts |= bit;
        case SPADES -> spades |= bit;
        default -> throw new IllegalStateException("Unknown suit " + card.suit());
      }
      counts += 1L << (value * 4);
    }
    int ranks = clubs | diamonds | hearts | spades;

    int flush = Integer.bitCount(clubs) >= Hand.SIZE ? clubs
        : Integer.bitCount(diamonds) >= Hand.SIZE ? diamonds
        : Integer.bitCount(hearts) >= Hand.SIZE ? hearts
        : Integer.bitCount(spades) >= Hand.SIZE ? spades
        : 0;
    if (flush != 0) {
      int high = straightHigh(flush);
      if (high != 0) {
        HandRank rank = high == ACE ? HandRank.ROYAL_FLUSH : HandRank.STRAIGHT_FLUSH;
        return pack(rank, high, 0, 0, 0, 0);
      }
    }

    int quads = 0;
    int trips = 0;
    int highPair = 0;
    int lowPair = 0;
    for (int value = ACE; value >= 2; value--) {
      int n = (int) (counts >>> (value * 4)) & 0xF;
      if (n == 4) {
        quads = value;
      } else if (n == 3 && trips == 0) {
        trips = value;
      } else if (n >= 2) {
        // A second three of a kind can only ever be used as a pair.
        if (highPair == 0) {
          highPair = value;
        } else if (lowPair == 0) {
          lowPair = value;
        }
      }
    }

    if (quads != 0) {
      return pack(HandRank.FOUR_OF_A_KIND, quads, highest(ranks & ~(1 << quads)), 0, 0, 0);
    }
    if (trips != 0 && highPair != 0) {
      return pack(HandRank.FULL_HOUSE, trips, highPair, 0, 0, 0);
    }
    if (flush != 0) {
      return packHighest(HandRank.FLUSH, flush, 0, 0, Hand.SIZE);
    }
    int straight = straightHigh(ranks);
    if (straight != 0) {
      return pack(HandRank.STRAIGHT, straight, 0, 0, 0, 0);
    }
    if (trips != 0) {
      return packHighest(HandRank.THREE_OF_A_KIND, ranks & ~(1 << trips), trips, 0, 2);
    }
    if (lowPair != 0) {
      int kicker = highest(ranks & ~(1 << highPair) & ~(1 << lowPair));
      return pack(HandRank.TWO_PAIR, highPair, lowPair, kicker, 0, 0);
    }
    if (highPair != 0) {
      return packHighest(HandRank.PAIR, ranks & ~(1 << highPair), highPair, 0, 3);
    }
    return packHighest(HandRank.HIGH_CARD, ranks, 0, 0, Hand.SIZE);
  }

  /** The category encoded in a score. */
  public static HandRank rankOf(int score) {
    return HandRank.ofStrength(score >>> CATEGORY_SHIFT);
  }

  /**
   * The top rank of the best straight in a mask of rank bits, or 0 if there is none. The
   * ace also counts as a one, so A-2-3-4-5 is a straight - the lowest, topped by its five.
   */
  private static int straightHigh(int ranks) {
    int withLowAce = ranks | ((ranks >>> ACE) & 1) << 1;
    for (int high = ACE; high >= Hand.SIZE; high--) {
      int run = 0x1F << (high - 4);
      if ((withLowAce & run) == run) {
        return high;
      }
    }
    return 0;
  }

  private static int highest(int ranks) {
    return ranks == 0 ? 0 : 31 - Integer.numberOfLeadingZeros(ranks);
  }

  private static int pack(HandRank rank, int a, int b, int c, int d, int e) {
    return rank.strength() << CATEGORY_SHIFT | a << 16 | b << 12 | c << 8 | d << 4 | e;
  }

  /**
   * Packs up to two fixed leading ranks followed by the {@code kickers} highest ranks of a
   * mask.
   */
  private static int packHighest(HandRank rank, int mask, int first, int second, int kickers) {
    int packed = 0;
    int slots = 0;
    if (first != 0) {
      packed = first;
      slots++;
    }
    if (second != 0) {
      packed = packed << 4 | second;
      slots++;
    }
    int remaining = mask;
    for (int i = 0; i < kickers; i++) {
      int value = highest(remaining);
      remaining &= ~(1 << value);
      packed = packed << 4 | value;
      slots++;
    }
    packed <<= 4 * (Hand.SIZE - slots);
    return rank.strength() << CATEGORY_SHIFT | packed;
  }

  // --- Turning a score back into the five cards that earned it ---------------------------

  private static List<Card> pickCards(Card[] cards, int n, int score) {
    HandRank rank = rankOf(score);
    int[] values = new int[Hand.SIZE];
    for (int i = 0; i < Hand.SIZE; i++) {
      values[i] = (score >>> (4 * (Hand.SIZE - 1 - i))) & 0xF;
    }
    List<Card> pool = new ArrayList<>(n);
    for (CardSuit suit : SUITS) { // a fixed order, so the same cards always read the same
      for (int i = 0; i < n; i++) {
        if (cards[i].suit() == suit) {
          pool.add(cards[i]);
        }
      }
    }
    List<Card> picked = new ArrayList<>(Hand.SIZE);
    switch (rank) {
      case ROYAL_FLUSH, STRAIGHT_FLUSH -> {
        pool.removeIf(card -> card.suit() != flushSuit(cards, n));
        takeRun(pool, values[0], picked);
      }
      case FLUSH -> {
        pool.removeIf(card -> card.suit() != flushSuit(cards, n));
        for (int value : values) {
          take(pool, value, 1, picked);
        }
      }
      case STRAIGHT -> takeRun(pool, values[0], picked);
      case FOUR_OF_A_KIND -> {
        take(pool, values[0], 4, picked);
        take(pool, values[1], 1, picked);
      }
      case FULL_HOUSE -> {
        take(pool, values[0], 3, picked);
        take(pool, values[1], 2, picked);
      }
      case THREE_OF_A_KIND -> {
        take(pool, values[0], 3, picked);
        take(pool, values[1], 1, picked);
        take(pool, values[2], 1, picked);
      }
      case TWO_PAIR -> {
        take(pool, values[0], 2, picked);
        take(pool, values[1], 2, picked);
        take(pool, values[2], 1, picked);
      }
      case PAIR -> {
        take(pool, values[0], 2, picked);
        take(pool, values[1], 1, picked);
        take(pool, values[2], 1, picked);
        take(pool, values[3], 1, picked);
      }
      case HIGH_CARD -> {
        for (int value : values) {
          take(pool, value, 1, picked);
        }
      }
      default -> throw new IllegalStateException("Unknown category " + rank);
    }
    return picked;
  }

  private static CardSuit flushSuit(Card[] cards, int n) {
    int[] perSuit = new int[SUITS.length];
    for (int i = 0; i < n; i++) {
      if (++perSuit[cards[i].suit().ordinal()] >= Hand.SIZE) {
        return cards[i].suit();
      }
    }
    throw new IllegalStateException("No flush in these cards");
  }

  /** Moves five cards of consecutive rank, from {@code high} down, into {@code picked}. */
  private static void takeRun(List<Card> pool, int high, List<Card> picked) {
    for (int value = high; value > high - Hand.SIZE; value--) {
      take(pool, value == 1 ? ACE : value, 1, picked);
    }
  }

  private static void take(List<Card> pool, int value, int howMany, List<Card> picked) {
    int taken = 0;
    for (int i = 0; i < pool.size() && taken < howMany; ) {
      if (pool.get(i).rank().getRankValue() == value) {
        picked.add(pool.remove(i));
        taken++;
      } else {
        i++;
      }
    }
    if (taken < howMany) {
      throw new IllegalStateException("Expected " + howMany + " cards of rank " + value);
    }
  }
}
