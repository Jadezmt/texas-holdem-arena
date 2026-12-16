package com.cardarena.server.match;

import com.cardarena.server.game.model.HandResult;
import java.time.Instant;
import java.util.List;

/** Read models for match history. */
public final class MatchDtos {

  private MatchDtos() {
  }

  /** One row of "my matches". */
  public record MatchSummary(
      long matchId,
      String roomName,
      Instant finishedAt,
      int playerCount,
      MatchVariant variant,
      int hands,
      int bigBlind,
      int placement,
      int netChips,
      Integer ratingBefore,
      Integer ratingAfter) {

    static MatchSummary of(MatchParticipant p) {
      Match m = p.getMatch();
      return new MatchSummary(m.getId(), m.getRoomName(), m.getFinishedAt(), m.getPlayerCount(),
          m.getVariant(), m.getHands(), m.getBigBlind(), p.getPlacement(), p.getNetChips(),
          p.getRatingBefore(), p.getRatingAfter());
    }
  }

  public record ParticipantView(
      Long userId,
      String name,
      boolean bot,
      int placement,
      int netChips,
      Integer ratingBefore,
      Integer ratingAfter) {

    static ParticipantView of(MatchParticipant p) {
      return new ParticipantView(p.getUserId(), p.getDisplayName(), p.isBot(), p.getPlacement(),
          p.getNetChips(), p.getRatingBefore(), p.getRatingAfter());
    }
  }

  /**
   * A full match: final standings plus every hand as it was played.
   *
   * @param handLog always empty for matches stored before the game became Hold'em
   */
  public record MatchDetail(
      long matchId,
      String roomName,
      Instant startedAt,
      Instant finishedAt,
      MatchVariant variant,
      int hands,
      int bigBlind,
      List<ParticipantView> participants,
      List<HandResult> handLog) {
  }
}
