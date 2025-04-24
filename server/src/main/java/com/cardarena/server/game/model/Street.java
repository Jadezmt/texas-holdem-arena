package com.cardarena.server.game.model;

/** The four betting rounds of a hand, in order. */
public enum Street {
  /** Hole cards only. */
  PREFLOP(0),
  /** Three community cards. */
  FLOP(3),
  /** A fourth community card. */
  TURN(4),
  /** The fifth and last community card. */
  RIVER(5);

  private final int boardCards;

  Street(int boardCards) {
    this.boardCards = boardCards;
  }

  /** How many community cards are face up on this street. */
  public int boardCards() {
    return boardCards;
  }

  /** The street after this one. Only valid before the river. */
  public Street next() {
    return values()[ordinal() + 1];
  }
}
