package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.hand.HandRank;
import com.cardarena.server.support.Cards;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShowdownTest {

  private static final List<Card> BOARD = Cards.of("2c 7d 9h Jc Ks");

  private final List<Seat> seats = new ArrayList<>();

  /** Seats a player with 1,000 chips who has put {@code committed} of them in the pot. */
  private Seat seat(String hole, int committed) {
    Seat seat = Seat.human(seats.size() + 1, "p" + (seats.size() + 1), 1000, true);
    seat.resetForMatch(1000);
    seat.deal(Cards.of(hole));
    seat.commit(committed);
    seats.add(seat);
    return seat;
  }

  @Test
  void theBestHandTakesThePot() {
    Seat kings = seat("Kh Kd", 100);
    Seat nines = seat("9s 9d", 100);

    Showdown.Award award = Showdown.award(seats, BOARD, 0);

    assertThat(award.won()).containsOnlyKeys(kings).containsEntry(kings, 200);
    assertThat(award.pots())
        .containsExactly(new HandResult.Pot(200, List.of(kings.playerId())));
    assertThat(award.hands().get(kings).rank()).isEqualTo(HandRank.THREE_OF_A_KIND);
    assertThat(award.hands()).containsOnlyKeys(kings, nines);
  }

  @Test
  void aFoldedSeatLeavesItsChipsBehindAndShowsNothing() {
    Seat folder = seat("Ah Ad", 60);
    Seat jacks = seat("Jh 3s", 100);
    Seat sevens = seat("7h 4s", 100);
    folder.fold();

    Showdown.Award award = Showdown.award(seats, BOARD, 0);

    assertThat(award.hands()).containsOnlyKeys(jacks, sevens);
    assertThat(award.won()).containsOnlyKeys(jacks).containsEntry(jacks, 260);
  }

  @Test
  void equalHandsSplitAndTheOddChipGoesLeftOfTheButton() {
    Seat button = seat("Ah 3d", 50);
    Seat left = seat("Ad 4s", 50);
    Seat folder = seat("5h 6h", 1);
    folder.fold();

    Showdown.Award award = Showdown.award(seats, BOARD, 0);

    // 101 chips between two ace-highs: the seat left of the button gets the extra one.
    assertThat(award.won()).containsEntry(left, 51).containsEntry(button, 50);
    assertThat(award.pots()).containsExactly(
        new HandResult.Pot(101, List.of(left.playerId(), button.playerId())));
  }

  @Test
  void aShortAllInCanOnlyWinWhatItCovered() {
    Seat shortStack = seat("Kh Kd", 40);
    Seat nines = seat("9s 9d", 100);
    Seat sevens = seat("7h 7s", 100);

    Showdown.Award award = Showdown.award(seats, BOARD, 0);

    assertThat(award.pots()).containsExactly(
        new HandResult.Pot(120, List.of(shortStack.playerId())),
        new HandResult.Pot(120, List.of(nines.playerId())));
    assertThat(award.won()).containsEntry(shortStack, 120).containsEntry(nines, 120)
        .doesNotContainKey(sevens);
  }
}
