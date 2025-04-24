package com.cardarena.server.game;

/** Redis key names, mirrored here so tests assert on the stored data itself. */
final class LeaderboardKeys {

  static final String RATING = "leaderboard:rating";

  private LeaderboardKeys() {
  }
}
