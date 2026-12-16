package com.cardarena.server.leaderboard;

public record LeaderboardEntry(
    int rank, long userId, String username, int rating, int gamesPlayed, int gamesWon) {
}
