package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StandingTest {

  private static final int BUY_IN = 500;

  private final List<Seat> seats = new ArrayList<>();

  private Seat seatWithStack(int stack) {
    Seat seat = Seat.human(seats.size() + 1, "p" + (seats.size() + 1), 1000, true);
    seat.resetForMatch(stack);
    seats.add(seat);
    return seat;
  }

  private Seat seatBustedInHand(int handNumber) {
    Seat seat = seatWithStack(0);
    seat.markBusted(handNumber);
    return seat;
  }

  @Test
  void seatsAreRankedByStackAndScoredAgainstTheBuyIn() {
    Seat middle = seatWithStack(500);
    Seat loser = seatWithStack(120);
    Seat winner = seatWithStack(880);

    List<Standing> standings = Standing.rank(seats, BUY_IN);

    assertThat(standings).extracting(Standing::playerId)
        .containsExactly(winner.playerId(), middle.playerId(), loser.playerId());
    assertThat(standings).extracting(Standing::placement).containsExactly(1, 2, 3);
    assertThat(standings).extracting(Standing::netChips).containsExactly(380, 0, -380);
  }

  @Test
  void equalStacksShareAPlacementAndTheNextOneIsSkipped() {
    seatWithStack(600);
    seatWithStack(600);
    seatWithStack(300);

    assertThat(Standing.rank(seats, BUY_IN)).extracting(Standing::placement)
        .containsExactly(1, 1, 3);
  }

  @Test
  void amongTheBustedWhoeverLastedLongerPlacesHigher() {
    Seat outFirst = seatBustedInHand(2);
    Seat survivor = seatWithStack(1500);
    Seat outLater = seatBustedInHand(5);

    List<Standing> standings = Standing.rank(seats, BUY_IN);

    assertThat(standings).extracting(Standing::playerId)
        .containsExactly(survivor.playerId(), outLater.playerId(), outFirst.playerId());
    assertThat(standings).extracting(Standing::placement).containsExactly(1, 2, 3);
  }

  @Test
  void aNewStandingCarriesNoRatingUntilOneIsApplied() {
    seatWithStack(700);

    Standing standing = Standing.rank(seats, BUY_IN).get(0);

    assertThat(standing.ratingBefore()).isNull();
    assertThat(standing.withRating(1000, 1016).ratingAfter()).isEqualTo(1016);
  }
}
