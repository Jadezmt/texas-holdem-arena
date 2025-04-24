package com.cardarena.server.game.model;

/**
 * A player's final position in a match.
 *
 * @param userId       {@code null} for bots
 * @param netChips     chips won (positive) or lost (negative) over the whole match: the
 *                     final stack minus the buy-in
 * @param placement    1 for the biggest stack; equal results share a placement, and among
 *                     seats that lost everything the one that lasted longer places higher
 * @param ratingBefore rating going in, or {@code null} if the match was not rated for them
 * @param ratingAfter  rating coming out, or {@code null} if the match was not rated for them
 */
public record Standing(
    String playerId,
    Long userId,
    String name,
    boolean bot,
    int netChips,
    int placement,
    Integer ratingBefore,
    Integer ratingAfter) {

  public Standing withRating(int before, int after) {
    return new Standing(playerId, userId, name, bot, netChips, placement, before, after);
  }
}
