package com.cardarena.engine.hand;

/**
 * The categories of a five-card poker hand, weakest first. The declaration order is the
 * ranking, and the constant names are what clients see on the wire.
 *
 * <p>A royal flush is simply the best straight flush; it is its own constant only because
 * players expect to see it named.
 */
public enum HandRank {
  HIGH_CARD,
  PAIR,
  TWO_PAIR,
  THREE_OF_A_KIND,
  STRAIGHT,
  FLUSH,
  FULL_HOUSE,
  FOUR_OF_A_KIND,
  STRAIGHT_FLUSH,
  ROYAL_FLUSH;

  private static final HandRank[] VALUES = values();

  /** Numeric strength of the category; higher is better. */
  public int strength() {
    return ordinal();
  }

  static HandRank ofStrength(int strength) {
    return VALUES[strength];
  }
}
