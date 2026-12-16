package com.cardarena.server.match;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.server.match.EloCalculator.Entrant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EloCalculatorTest {

  @Test
  void evenlyMatchedDuelMovesHalfTheKFactor() {
    Map<String, Integer> deltas = EloCalculator.deltas(List.of(
        new Entrant("winner", 1000, 3), new Entrant("loser", 1000, 1)));

    assertThat(deltas).containsEntry("winner", 16).containsEntry("loser", -16);
  }

  @Test
  void aDrawBetweenEqualsChangesNothing() {
    Map<String, Integer> deltas = EloCalculator.deltas(List.of(
        new Entrant("a", 1200, 2), new Entrant("b", 1200, 2)));

    assertThat(deltas.values()).containsOnly(0);
  }

  @Test
  void beatingAStrongerOpponentIsWorthMoreThanBeatingAWeakerOne() {
    int upset = EloCalculator.deltas(List.of(
        new Entrant("underdog", 1000, 3), new Entrant("favourite", 1400, 0))).get("underdog");
    int expected = EloCalculator.deltas(List.of(
        new Entrant("favourite", 1400, 3), new Entrant("underdog", 1000, 0))).get("favourite");

    assertThat(upset).isGreaterThan(16);
    assertThat(expected).isBetween(1, 15);
  }

  @Test
  void multiplayerMatchIsBoundedByTheKFactorAndRoughlyZeroSum() {
    Map<String, Integer> deltas = EloCalculator.deltas(List.of(
        new Entrant("first", 1000, 9),
        new Entrant("second", 1000, 6),
        new Entrant("third", 1000, 3),
        new Entrant("fourth", 1000, 0)));

    assertThat(deltas.get("first")).isEqualTo(16);
    assertThat(deltas.get("fourth")).isEqualTo(-16);
    assertThat(deltas.get("second")).isGreaterThan(deltas.get("third"));
    assertThat(deltas.values()).allMatch(d -> Math.abs(d) <= EloCalculator.K_FACTOR);
    assertThat(deltas.values().stream().mapToInt(Integer::intValue).sum()).isBetween(-2, 2);
  }

  @Test
  void aLonePlayerGainsNothing() {
    assertThat(EloCalculator.deltas(List.of(new Entrant("solo", 1000, 5))))
        .containsEntry("solo", 0);
  }

  @Test
  void expectedScoreIsSymmetric() {
    assertThat(EloCalculator.expectedScore(1000, 1000)).isEqualTo(0.5);
    assertThat(EloCalculator.expectedScore(1200, 1000) + EloCalculator.expectedScore(1000, 1200))
        .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
  }
}
