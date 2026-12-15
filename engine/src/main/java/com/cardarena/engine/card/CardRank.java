package com.cardarena.engine.card;

/**
 * The thirteen ranks of a standard deck, ordered from lowest (two) to highest (ace).
 */
public enum CardRank {
  TWO(2, "2"),
  THREE(3, "3"),
  FOUR(4, "4"),
  FIVE(5, "5"),
  SIX(6, "6"),
  SEVEN(7, "7"),
  EIGHT(8, "8"),
  NINE(9, "9"),
  TEN(10, "10"),
  JACK(11, "J"),
  QUEEN(12, "Q"),
  KING(13, "K"),
  ACE(14, "A");

  private final int rankValue;
  private final String symbol;

  CardRank(int value, String symbol) {
    this.rankValue = value;
    this.symbol = symbol;
  }

  /** Numeric strength used for comparisons: 2 for a two up to 14 for an ace. */
  public int getRankValue() {
    return rankValue;
  }

  /** Short display symbol, e.g. {@code "A"} or {@code "10"}. */
  public String getSymbol() {
    return symbol;
  }
}
