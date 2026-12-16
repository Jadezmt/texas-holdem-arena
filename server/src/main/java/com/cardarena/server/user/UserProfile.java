package com.cardarena.server.user;

/**
 * A player as they see themselves.
 *
 * @param rank  leaderboard position, or {@code null} before the player's first match
 * @param chips chips in the player's wallet, not counting any currently on a table
 */
public record UserProfile(
    long id, String username, int rating, int gamesPlayed, int gamesWon, Integer rank,
    long chips) {

  public static UserProfile of(User user, Integer rank, long chips) {
    return new UserProfile(user.getId(), user.getUsername(), user.getRating(),
        user.getGamesPlayed(), user.getGamesWon(), rank, chips);
  }
}
