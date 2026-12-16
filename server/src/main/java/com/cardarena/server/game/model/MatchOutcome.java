package com.cardarena.server.game.model;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything needed to persist and pay out a finished match, detached from the live room.
 *
 * @param matchKey identifies the match in the chip ledger; the buy-ins were recorded under it
 * @param hands    hands actually played, which is fewer than planned if the match ended early
 * @param buyIn    chips each player put on the table when the match started
 */
public record MatchOutcome(
    String matchKey,
    String roomCode,
    String roomName,
    int hands,
    int bigBlind,
    int buyIn,
    Instant startedAt,
    Instant finishedAt,
    List<Standing> standings,
    List<HandResult> handLog) {

  /**
   * What each human player takes back from the table: their final stack, which is their
   * buy-in plus or minus their result. Never negative - a stack cannot go below zero.
   */
  public Map<Long, Long> payouts() {
    Map<Long, Long> payouts = new LinkedHashMap<>();
    for (Standing standing : standings) {
      if (standing.userId() != null) {
        payouts.put(standing.userId(), (long) buyIn + standing.netChips());
      }
    }
    return payouts;
  }
}
