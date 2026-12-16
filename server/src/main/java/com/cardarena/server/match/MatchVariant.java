package com.cardarena.server.match;

/** Which game a stored match was played as. */
public enum MatchVariant {
  /** The earlier three-card game. Its stored log has a different shape and is not served. */
  THREE_CARD,
  /** No-Limit Texas Hold'em. */
  HOLDEM
}
