package com.cardarena.engine.hand;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.CardRank;
import com.cardarena.engine.card.CardSuit;
import com.cardarena.engine.card.Deck;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * A deliberately simple reference evaluator used only to cross-check the real one: classify
 * exactly five cards by sorting and counting, and take the best of every five-card
 * combination. Shares no code with {@link HandEvaluator}.
 */
final class NaiveEvaluator {

  private NaiveEvaluator() {
  }

  record Result(HandRank rank, List<Integer> tieBreakers) implements Comparable<Result> {

    @Override
    public int compareTo(Result other) {
      int byRank = rank.compareTo(other.rank);
      if (byRank != 0) {
        return byRank;
      }
      for (int i = 0; i < tieBreakers.size(); i++) {
        int byCard = Integer.compare(tieBreakers.get(i), other.tieBreakers.get(i));
        if (byCard != 0) {
          return byCard;
        }
      }
      return 0;
    }
  }

  static Result bestOfSeven(List<Card> cards) {
    Result best = null;
    int n = cards.size();
    for (int a = 0; a < n; a++) {
      for (int b = a + 1; b < n; b++) {
        for (int c = b + 1; c < n; c++) {
          for (int d = c + 1; d < n; d++) {
            for (int e = d + 1; e < n; e++) {
              Result candidate = classify(List.of(
                  cards.get(a), cards.get(b), cards.get(c), cards.get(d), cards.get(e)));
              if (best == null || candidate.compareTo(best) > 0) {
                best = candidate;
              }
            }
          }
        }
      }
    }
    return best;
  }

  static Result classify(List<Card> five) {
    List<Integer> values = five.stream()
        .map(c -> c.rank().getRankValue())
        .sorted(Comparator.reverseOrder())
        .toList();
    boolean flush = five.stream().map(Card::suit).distinct().count() == 1;
    boolean wheel = values.equals(List.of(14, 5, 4, 3, 2));
    boolean run = true;
    for (int i = 1; i < 5; i++) {
      run &= values.get(i - 1) - values.get(i) == 1;
    }
    boolean straight = run || wheel;
    int straightHigh = wheel ? 5 : values.get(0);

    // Rank values grouped by how often they occur: most frequent first, then highest.
    Map<Integer, Integer> counts = new TreeMap<>();
    values.forEach(v -> counts.merge(v, 1, Integer::sum));
    List<Integer> grouped = new ArrayList<>(counts.keySet());
    grouped.sort(Comparator.<Integer, Integer>comparing(counts::get).reversed()
        .thenComparing(Comparator.reverseOrder()));
    List<Integer> shape = grouped.stream().map(counts::get).toList();

    if (straight && flush) {
      return new Result(straightHigh == 14 ? HandRank.ROYAL_FLUSH : HandRank.STRAIGHT_FLUSH,
          List.of(straightHigh));
    }
    if (shape.equals(List.of(4, 1))) {
      return new Result(HandRank.FOUR_OF_A_KIND, grouped);
    }
    if (shape.equals(List.of(3, 2))) {
      return new Result(HandRank.FULL_HOUSE, grouped);
    }
    if (flush) {
      return new Result(HandRank.FLUSH, values);
    }
    if (straight) {
      return new Result(HandRank.STRAIGHT, List.of(straightHigh));
    }
    if (shape.equals(List.of(3, 1, 1))) {
      return new Result(HandRank.THREE_OF_A_KIND, grouped);
    }
    if (shape.equals(List.of(2, 2, 1))) {
      return new Result(HandRank.TWO_PAIR, grouped);
    }
    if (shape.equals(List.of(2, 1, 1, 1))) {
      return new Result(HandRank.PAIR, grouped);
    }
    return new Result(HandRank.HIGH_CARD, values);
  }

  static List<Card> randomCards(Random random, int count) {
    Deck deck = new Deck();
    deck.shuffle(random);
    return deck.deal(count);
  }

  /**
   * Seven cards built around five to seven suited cards in a row, with the rest random, so
   * straight flushes, royal flushes and near misses all turn up.
   */
  static List<Card> randomSuitedRun(Random random) {
    CardSuit suit = CardSuit.values()[random.nextInt(4)];
    CardRank[] ranks = CardRank.values();
    int length = 4 + random.nextInt(3);
    int low = random.nextInt(ranks.length - length + 2) - 1; // -1 starts the run at the ace
    List<Card> cards = new ArrayList<>();
    for (int i = 0; i < length; i++) {
      int index = low + i;
      cards.add(new Card(suit, index < 0 ? CardRank.ACE : ranks[index]));
    }
    Deck deck = new Deck();
    deck.shuffle(random);
    for (Card card : deck.deal(Deck.SIZE)) {
      if (cards.size() == 7) {
        break;
      }
      if (!cards.contains(card)) {
        cards.add(card);
      }
    }
    return cards;
  }
}
