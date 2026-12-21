package com.cardarena.server.game.model;

import java.util.ArrayList;
import java.util.List;

/** Seat order around the table: who sits after whom, and how far a seat is from the button. */
final class TableRing {

  private TableRing() {
  }

  /** The seat after {@code index}, going round the table. */
  static int next(List<Seat> seats, int index) {
    return (index + 1) % seats.size();
  }

  /** The first seat with chips after {@code index}, going round the table. */
  static int nextFunded(List<Seat> seats, int index) {
    int candidate = index;
    for (int i = 0; i < seats.size(); i++) {
      candidate = next(seats, candidate);
      if (seats.get(candidate).stack() > 0) {
        return candidate;
      }
    }
    throw new IllegalStateException("No seat has chips");
  }

  /** Every seat with chips, starting left of {@code index} and ending with it. */
  static List<Integer> fundedAfter(List<Seat> seats, int index) {
    List<Integer> order = new ArrayList<>();
    int candidate = index;
    for (int i = 0; i < seats.size(); i++) {
      candidate = next(seats, candidate);
      if (seats.get(candidate).stack() > 0) {
        order.add(candidate);
      }
    }
    return order;
  }

  /** How many seats left of the button a seat is; the button itself is furthest. */
  static int distanceFromButton(List<Seat> seats, Seat seat, int buttonIndex) {
    int distance = Math.floorMod(seats.indexOf(seat) - buttonIndex, seats.size());
    return distance == 0 ? seats.size() : distance;
  }
}
