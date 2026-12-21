package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TableRingTest {

  /** One seat per stack given, in table order. */
  private static List<Seat> seatsWithStacks(int... stacks) {
    List<Seat> seats = new ArrayList<>();
    for (int i = 0; i < stacks.length; i++) {
      Seat seat = Seat.human(i + 1, "p" + (i + 1), 1000, true);
      seat.resetForMatch(stacks[i]);
      seats.add(seat);
    }
    return seats;
  }

  @Test
  void theSeatAfterTheLastIsTheFirst() {
    List<Seat> seats = seatsWithStacks(500, 500, 500);

    assertThat(TableRing.next(seats, 0)).isEqualTo(1);
    assertThat(TableRing.next(seats, 2)).isZero();
  }

  @Test
  void theButtonSkipsSeatsWithoutChips() {
    List<Seat> seats = seatsWithStacks(500, 0, 0, 500);

    assertThat(TableRing.nextFunded(seats, 0)).isEqualTo(3);
    assertThat(TableRing.nextFunded(seats, 3)).isZero();
  }

  @Test
  void beforeTheFirstHandTheButtonGoesToTheFirstSeatWithChips() {
    assertThat(TableRing.nextFunded(seatsWithStacks(0, 500, 500), -1)).isEqualTo(1);
  }

  @Test
  void aTableWithNoChipsHasNowhereToPutTheButton() {
    List<Seat> seats = seatsWithStacks(0, 0);

    assertThatThrownBy(() -> TableRing.nextFunded(seats, 0))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void dealingOrderStartsLeftOfTheButtonAndEndsOnIt() {
    List<Seat> seats = seatsWithStacks(500, 500, 0, 500);

    assertThat(TableRing.fundedAfter(seats, 1)).containsExactly(3, 0, 1);
  }

  @Test
  void theButtonIsFurthestFromItself() {
    List<Seat> seats = seatsWithStacks(500, 500, 500, 500);

    assertThat(TableRing.distanceFromButton(seats, seats.get(2), 1)).isEqualTo(1);
    assertThat(TableRing.distanceFromButton(seats, seats.get(0), 1)).isEqualTo(3);
    assertThat(TableRing.distanceFromButton(seats, seats.get(1), 1)).isEqualTo(4);
  }
}
