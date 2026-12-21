package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.hand.Hand;
import com.cardarena.engine.hand.HandEvaluator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Decides who wins what when the hands are turned up. It only reads the table: paying the
 * chips out is left to the hand.
 */
final class Showdown {

  private Showdown() {
  }

  /**
   * The outcome of a showdown.
   *
   * @param pots  the main pot and any side pots, each with the players who won it
   * @param won   chips collected by every seat that won something
   * @param hands the best five cards of every seat that had to show
   */
  record Award(List<HandResult.Pot> pots, Map<Seat, Integer> won, Map<Seat, Hand> hands) {
  }

  /**
   * Awards the pots. Each pot goes to the best hand among the seats eligible for it; equal
   * hands split it, and chips that do not divide evenly go one at a time to the winners
   * nearest the button's left.
   */
  static Award award(List<Seat> seats, List<Card> board, int buttonIndex) {
    Map<Seat, Hand> hands = new LinkedHashMap<>();
    List<PotBuilder.Stake> stakes = new ArrayList<>();
    for (int i = 0; i < seats.size(); i++) {
      Seat seat = seats.get(i);
      if (!seat.isInHand()) {
        continue;
      }
      stakes.add(new PotBuilder.Stake(i, seat.committed(), seat.hasFolded()));
      if (seat.isLive()) {
        List<Card> cards = new ArrayList<>(seat.holeCards());
        cards.addAll(board);
        hands.put(seat, HandEvaluator.evaluate(cards));
      }
    }
    Map<Seat, Integer> won = new LinkedHashMap<>();
    List<HandResult.Pot> pots = new ArrayList<>();
    for (PotBuilder.Pot share : PotBuilder.build(stakes)) {
      List<Seat> eligible = share.eligible().stream().map(seats::get).toList();
      Hand best = eligible.stream().map(hands::get).max(Comparator.naturalOrder()).orElseThrow();
      List<Seat> winners = eligible.stream()
          .filter(s -> hands.get(s).compareTo(best) == 0)
          .sorted(Comparator.comparingInt(
              (Seat s) -> TableRing.distanceFromButton(seats, s, buttonIndex)))
          .toList();
      int each = share.amount() / winners.size();
      int odd = share.amount() % winners.size();
      for (int i = 0; i < winners.size(); i++) {
        won.merge(winners.get(i), each + (i < odd ? 1 : 0), Integer::sum);
      }
      pots.add(new HandResult.Pot(share.amount(),
          winners.stream().map(Seat::playerId).toList()));
    }
    return new Award(pots, won, hands);
  }
}
