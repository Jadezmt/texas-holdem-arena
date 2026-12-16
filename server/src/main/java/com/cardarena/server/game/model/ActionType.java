package com.cardarena.server.game.model;

/**
 * Everything a seat can be seen doing. Players send only {@link #FOLD}, {@link #CHECK},
 * {@link #CALL} and {@link #RAISE}; the rest are how the server describes what happened.
 */
public enum ActionType {
  SMALL_BLIND,
  BIG_BLIND,
  FOLD,
  CHECK,
  CALL,
  /** The first voluntary bet on a street. Requested as a {@link #RAISE}. */
  BET,
  RAISE,
  /** Any call, bet or raise that put the seat's last chip in. */
  ALL_IN
}
