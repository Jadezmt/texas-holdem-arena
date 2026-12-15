package com.cardarena.engine.card;

/**
 * The four suits of a standard deck. Suits never break ties in poker.
 */
public enum CardSuit {
  CLUBS("♣"),
  DIAMONDS("♦"),
  HEARTS("♥"),
  SPADES("♠");

  private final String symbol;

  CardSuit(String symbol) {
    this.symbol = symbol;
  }

  public String getSymbol() {
    return symbol;
  }
}
