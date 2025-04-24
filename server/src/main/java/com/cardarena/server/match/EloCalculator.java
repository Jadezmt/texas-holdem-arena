package com.cardarena.server.match;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Elo ratings generalised to more than two players: a match is scored as a round-robin of
 * pairwise results, and the K-factor is spread across a player's opponents so a six-player
 * match moves ratings about as much as a duel.
 */
public final class EloCalculator {

  /** Maximum rating change from a single match. */
  public static final int K_FACTOR = 32;

  /** Bots have no account; they are treated as opponents of this fixed strength. */
  public static final int BOT_RATING = 1000;

  private EloCalculator() {
  }

  /**
   * @param rating rating before the match
   * @param result the player's result in the match, higher being better; only the ordering
   *               between players matters, not the size of the gap
   */
  public record Entrant(String id, int rating, int result) {
  }

  /** Returns each entrant's rating change, keyed by entrant id. Changes sum to roughly zero. */
  public static Map<String, Integer> deltas(List<Entrant> entrants) {
    Map<String, Integer> deltas = new LinkedHashMap<>();
    int opponents = entrants.size() - 1;
    for (Entrant player : entrants) {
      if (opponents < 1) {
        deltas.put(player.id(), 0);
        continue;
      }
      double surplus = 0;
      for (Entrant other : entrants) {
        if (other == player) {
          continue;
        }
        surplus += actualScore(player, other) - expectedScore(player.rating(), other.rating());
      }
      deltas.put(player.id(), (int) Math.round(K_FACTOR * surplus / opponents));
    }
    return deltas;
  }

  /** Probability that a player rated {@code rating} beats one rated {@code opponentRating}. */
  static double expectedScore(int rating, int opponentRating) {
    return 1.0 / (1.0 + Math.pow(10, (opponentRating - rating) / 400.0));
  }

  private static double actualScore(Entrant player, Entrant other) {
    int cmp = Integer.compare(player.result(), other.result());
    return cmp > 0 ? 1.0 : cmp == 0 ? 0.5 : 0.0;
  }
}
