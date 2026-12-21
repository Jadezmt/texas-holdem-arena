package com.cardarena.server.game.model;

/**
 * A counter that only goes up. A room owns its counters and lends them to each hand, so the
 * numbers keep rising from one hand to the next and an id from an earlier hand can never
 * match a later one.
 */
final class Sequence {

  private long value;

  /** Moves on to the next number and returns it. */
  long next() {
    return ++value;
  }

  long value() {
    return value;
  }
}
