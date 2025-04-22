package com.cardarena.engine.card;

import java.util.Objects;

/**
 * An immutable playing card. Two cards are equal when both suit and rank match, which makes
 * cards safe to use as map keys and to send across threads.
 */
public record Card(CardSuit suit, CardRank rank) {

  public Card {
    Objects.requireNonNull(suit, "suit");
    Objects.requireNonNull(rank, "rank");
  }

  @Override
  public String toString() {
    return suit.getSymbol() + rank.getSymbol();
  }
}
