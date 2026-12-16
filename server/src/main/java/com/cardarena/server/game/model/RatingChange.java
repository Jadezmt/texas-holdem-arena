package com.cardarena.server.game.model;

/** A player's rating on either side of one match. */
public record RatingChange(int before, int after) {

  public int delta() {
    return after - before;
  }
}
