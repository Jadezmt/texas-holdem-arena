package com.cardarena.server.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cardarena.server.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;

/** Match history across the change of game, against the real schema. */
class MatchHistoryIT extends IntegrationTest {

  /** A round log exactly as the three-card game stored it; nothing about it fits Hold'em. */
  private static final String THREE_CARD_LOG = """
      [{"round": 1, "pot": 50, "entries": [
        {"playerId": "u1", "name": "legacy", "bot": false, "folded": false,
         "cards": [{"suit": "SPADES", "rank": "ACE"}, {"suit": "SPADES", "rank": "KING"},
                   {"suit": "SPADES", "rank": "QUEEN"}],
         "handRank": "STRAIGHT_FLUSH", "winner": true, "chips": 20, "auto": false}]}]
      """;

  @Test
  void aMatchPlayedBeforeHoldemIsStillListedButItsLogIsNotServed() {
    Account account = register("legacy");
    long matchId = jdbc.sql("""
            insert into matches (room_code, room_name, variant, hands, player_count, big_blind,
                                 hand_log, started_at, finished_at)
            values ('OLD001', 'Old table', 'THREE_CARD', 2, 1, 10, cast(:log as jsonb),
                    now() - interval '1 hour', now() - interval '50 minutes')
            returning id
            """)
        .param("log", THREE_CARD_LOG)
        .query(Long.class).single();
    jdbc.sql("""
            insert into match_participants (match_id, user_id, display_name, bot, placement,
                                            net_chips, rating_before, rating_after)
            values (:match, :user, :name, false, 1, 20, 1000, 1008)
            """)
        .param("match", matchId).param("user", account.id()).param("name", account.username())
        .update();

    JsonNode row = get("/api/matches", account.token()).body().get("content").get(0);
    assertThat(row.get("matchId").asLong()).isEqualTo(matchId);
    assertThat(row.get("variant").asString()).isEqualTo("THREE_CARD");
    assertThat(row.get("hands").asInt()).as("the rounds it had").isEqualTo(2);
    assertThat(row.get("bigBlind").asInt()).as("its ante").isEqualTo(10);
    assertThat(row.get("netChips").asInt()).isEqualTo(20);

    Response detail = get("/api/matches/" + matchId, account.token());
    assertThat(detail.status()).isEqualTo(200);
    assertThat(detail.body().get("variant").asString()).isEqualTo("THREE_CARD");
    assertThat(detail.body().get("participants")).hasSize(1);
    assertThat(detail.body().get("handLog").isArray()).isTrue();
    assertThat(detail.body().get("handLog")).isEmpty();
  }

  @Test
  void theDatabaseRefusesAMatchOfAnUnknownGame() {
    assertThatThrownBy(() -> jdbc.sql("""
            insert into matches (room_code, room_name, variant, hands, player_count, big_blind,
                                 hand_log, started_at, finished_at)
            values ('BAD001', 'Bad', 'BRIDGE', 1, 1, 10, '[]'::jsonb, now(), now())
            """).update())
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
