package com.cardarena.server.game.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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

  /**
   * Ranks the seats of a finished match by their stacks, best first.
   *
   * @param buyIn the stack every seat started the match with
   */
  static List<Standing> rank(List<Seat> seats, int buyIn) {
    List<Standing> standings = new ArrayList<>();
    for (Seat seat : seats) {
      int ahead = (int) seats.stream().filter(other -> outlasted(other, seat)).count();
      standings.add(new Standing(seat.playerId(), seat.userId(), seat.name(), seat.isBot(),
          seat.stack() - buyIn, ahead + 1, null, null));
    }
    standings.sort(Comparator.comparingInt(Standing::placement));
    return List.copyOf(standings);
  }

  /** Whether {@code a} finished strictly ahead of {@code b}. */
  private static boolean outlasted(Seat a, Seat b) {
    if (a.stack() != b.stack()) {
      return a.stack() > b.stack();
    }
    // Both lost everything: whoever went out in a later hand did better.
    return a.stack() == 0 && a.bustedAtHand() > b.bustedAtHand();
  }
}
