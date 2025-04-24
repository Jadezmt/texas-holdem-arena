package com.cardarena.server.game.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.Deck;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.TurnOptions;
import com.cardarena.server.support.Cards;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Test fixture: a room of people with a match under way, driven by seat number, and dealt
 * from decks stacked so every card is known.
 *
 * <p>Seats are numbered from 0; seat {@code n} is user {@code n + 1}, player id
 * {@code "u" + (n + 1)}. The button starts on seat 0. With a big blind of 10 every stack
 * starts at 500.
 */
final class Table {

  static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

  final GameRoom room;

  Table(int seats) {
    this(seats, 10, 10);
  }

  Table(int seats, int bigBlind, int totalHands) {
    room = new GameRoom("ROOM01", "Test table", 6, totalHands, bigBlind, NOW);
    for (int i = 0; i < seats; i++) {
      room.addHuman(i + 1, "p" + (i + 1), 1000, true);
    }
    room.startMatch(NOW, "match-key");
  }

  static String id(int seat) {
    return "u" + (seat + 1);
  }

  Seat seat(int seat) {
    return room.seat(id(seat)).orElseThrow();
  }

  /** Overrides a stack before a deal, to set up short stacks without playing for them. */
  Table stack(int seat, int chips) {
    seat(seat).resetForMatch(chips);
    return this;
  }

  /**
   * Deals the next hand from a stacked deck.
   *
   * @param board the community cards in the order they will appear; missing ones are filled
   * @param holes each seat's two hole cards by seat number; {@code null} or missing seats
   *              get whatever is left
   */
  Table deal(String board, String... holes) {
    List<Seat> seats = room.seats();
    int button = nextButton(seats);
    Set<Card> named = new LinkedHashSet<>(Cards.of(board));
    for (String hole : holes) {
      named.addAll(Cards.of(hole));
    }
    List<Card> spare = new ArrayList<>(new Deck().deal(Deck.SIZE));
    spare.removeAll(named);

    List<Card> order = new ArrayList<>();
    for (int step = 1; step <= seats.size(); step++) {
      int index = (button + step) % seats.size();
      if (seats.get(index).stack() == 0) {
        continue;
      }
      List<Card> hole = index < holes.length ? Cards.of(holes[index]) : List.of();
      order.addAll(hole.isEmpty() ? List.of(spare.remove(0), spare.remove(0)) : hole);
    }
    List<Card> community = Cards.of(board);
    while (community.size() < 5) {
      community.add(spare.remove(0));
    }
    order.addAll(community);
    room.startHand(Deck.of(order));
    return this;
  }

  private int nextButton(List<Seat> seats) {
    String dealer = room.snapshot(NOW).dealerId();
    int index = -1;
    for (int i = 0; i < seats.size(); i++) {
      if (seats.get(i).playerId().equals(dealer)) {
        index = i;
      }
    }
    for (int step = 1; step <= seats.size(); step++) {
      int candidate = (index + step) % seats.size();
      if (seats.get(candidate).stack() > 0) {
        return candidate;
      }
    }
    throw new IllegalStateException("No seat has chips");
  }

  // --- Acting ----------------------------------------------------------------------------

  Table fold(int seat) {
    return act(seat, ActionType.FOLD, null);
  }

  Table check(int seat) {
    return act(seat, ActionType.CHECK, null);
  }

  Table call(int seat) {
    return act(seat, ActionType.CALL, null);
  }

  Table raiseTo(int seat, int amount) {
    return act(seat, ActionType.RAISE, amount);
  }

  Table allIn(int seat) {
    return act(seat, ActionType.RAISE, turn().maxRaiseTo());
  }

  Table act(int seat, ActionType type, Integer amount) {
    TurnOptions turn = room.turn();
    assertThat(turn).as("someone should be to act").isNotNull();
    room.act(id(seat), turn.actionId(), type, amount);
    return this;
  }

  /** Everyone checks until the hand is settled. */
  Table checkDown() {
    while (room.turn() != null) {
      TurnOptions turn = room.turn();
      room.act(turn.playerId(), turn.actionId(), ActionType.CHECK, null);
    }
    return this;
  }

  /** Deals out an all-in board and settles the hand. */
  Table runOut() {
    while (room.isRunningOut()) {
      room.advanceRunout();
    }
    return this;
  }

  // --- Looking ---------------------------------------------------------------------------

  RoomSnapshot snapshot() {
    return room.snapshot(NOW);
  }

  TurnOptions turn() {
    return room.turn();
  }

  PlayerView view(int seat) {
    return snapshot().players().get(seat);
  }

  int stackOf(int seat) {
    return seat(seat).stack();
  }

  HandResult result() {
    assertThat(room.status()).isEqualTo(RoomStatus.SHOWDOWN);
    return snapshot().showdown();
  }

  HandResult.Entry entry(int seat) {
    return result().entries().stream()
        .filter(e -> e.playerId().equals(id(seat)))
        .findFirst()
        .orElseThrow();
  }
}
