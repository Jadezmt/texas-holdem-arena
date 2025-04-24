package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.server.game.model.PotBuilder.Pot;
import com.cardarena.server.game.model.PotBuilder.Stake;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PotBuilderTest {

  private static Stake in(int seat, int committed) {
    return new Stake(seat, committed, false);
  }

  private static Stake folded(int seat, int committed) {
    return new Stake(seat, committed, true);
  }

  @Test
  void equalStakesMakeOnePot() {
    assertThat(PotBuilder.build(List.of(in(0, 100), in(1, 100), in(2, 100))))
        .containsExactly(new Pot(300, List.of(0, 1, 2)));
  }

  @Test
  void aShortAllInCapsTheMainPotAndTheRestIsASidePot() {
    assertThat(PotBuilder.build(List.of(in(0, 40), in(1, 100), in(2, 100))))
        .containsExactly(new Pot(120, List.of(0, 1, 2)), new Pot(120, List.of(1, 2)));
  }

  @Test
  void everyDistinctAllInAddsALayer() {
    assertThat(PotBuilder.build(List.of(in(0, 100), in(1, 250), in(2, 500), in(3, 500))))
        .containsExactly(
            new Pot(400, List.of(0, 1, 2, 3)),
            new Pot(450, List.of(1, 2, 3)),
            new Pot(500, List.of(2, 3)));
  }

  @Test
  void foldedChipsStayInThePotsTheyReachedButCannotWinThem() {
    assertThat(PotBuilder.build(List.of(folded(0, 60), in(1, 40), in(2, 100), in(3, 100))))
        .containsExactly(
            new Pot(160, List.of(1, 2, 3)),   // 40 from everyone
            new Pot(140, List.of(2, 3)));     // 20 more from the folder, 60 from the others
  }

  @Test
  void aFoldedSeatDoesNotCreateALayerOfItsOwn() {
    assertThat(PotBuilder.build(List.of(folded(0, 30), in(1, 100), in(2, 100))))
        .containsExactly(new Pot(230, List.of(1, 2)));
  }

  @Test
  void deadMoneyAboveEveryLiveStakeJoinsTheLastPotRatherThanVanishing() {
    assertThat(PotBuilder.build(List.of(folded(0, 150), in(1, 100), in(2, 100))))
        .containsExactly(new Pot(350, List.of(1, 2)));
  }

  @Test
  void nothingAtStakeMeansNoPots() {
    assertThat(PotBuilder.build(List.of())).isEmpty();
    assertThat(PotBuilder.build(List.of(in(0, 0), in(1, 0)))).isEmpty();
  }

  @Test
  void potsAlwaysAddUpToTheStakesAndNarrowAsTheyGo() {
    Random random = new Random(42);
    for (int round = 0; round < 5_000; round++) {
      List<Stake> stakes = new ArrayList<>();
      int seats = 2 + random.nextInt(5);
      int total = 0;
      boolean anyoneIn = false;
      for (int seat = 0; seat < seats; seat++) {
        int committed = random.nextInt(8) * 25;
        boolean folded = random.nextInt(3) == 0;
        stakes.add(new Stake(seat, committed, folded));
        total += committed;
        anyoneIn |= !folded && committed > 0;
      }
      List<Pot> pots = PotBuilder.build(stakes);
      if (!anyoneIn) {
        assertThat(pots).isEmpty();
        continue;
      }
      assertThat(pots.stream().mapToInt(Pot::amount).sum()).isEqualTo(total);
      for (int i = 0; i < pots.size(); i++) {
        assertThat(pots.get(i).eligible()).isNotEmpty();
        assertThat(pots.get(i).amount()).isPositive();
        if (i > 0) {
          assertThat(pots.get(i - 1).eligible()).containsAll(pots.get(i).eligible());
          assertThat(pots.get(i).eligible().size())
              .isLessThan(pots.get(i - 1).eligible().size());
        }
      }
    }
  }
}
