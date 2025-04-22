package com.cardarena.engine.hand;

import com.cardarena.engine.card.Card;
import java.util.List;

/**
 * The best five-card poker hand that could be made from a set of cards.
 *
 * <p>Hands are immutable and totally ordered by strength: {@link #compareTo(Hand)} is
 * positive when this hand beats the other. Suits never break ties, so two different sets of
 * cards can compare as equal - that is a split pot. For the same reason the ordering is
 * deliberately not consistent with {@link #equals(Object)}, which also compares the cards.
 */
public final class Hand implements Comparable<Hand> {

  /** Number of cards in a poker hand. */
  public static final int SIZE = 5;

  private final HandRank rank;
  private final List<Card> cards;
  private final int score;

  Hand(HandRank rank, List<Card> cards, int score) {
    this.rank = rank;
    this.cards = List.copyOf(cards);
    this.score = score;
  }

  /** The category of this hand. */
  public HandRank rank() {
    return rank;
  }

  /**
   * The five cards making the hand, in reading order: the cards that form the category
   * first (the pair, the trips, the straight from its top card down), then the kickers from
   * highest to lowest. A five-high straight reads 5-4-3-2-A.
   */
  public List<Card> cards() {
    return cards;
  }

  /**
   * The hand's strength as a single number: a stronger hand always has a larger score and
   * hands that tie have the same score. See {@link HandEvaluator#score}.
   */
  public int score() {
    return score;
  }

  @Override
  public int compareTo(Hand other) {
    return Integer.compare(score, other.score);
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof Hand other && score == other.score && cards.equals(other.cards);
  }

  @Override
  public int hashCode() {
    return 31 * score + cards.hashCode();
  }

  @Override
  public String toString() {
    return rank + cards.toString();
  }
}
