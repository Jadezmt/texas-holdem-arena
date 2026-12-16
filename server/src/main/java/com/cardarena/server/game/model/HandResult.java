package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.hand.HandRank;
import java.util.List;

/**
 * The settled outcome of one hand. Sent to clients at showdown and stored verbatim in the
 * match's hand log.
 *
 * @param board   the community cards, as far as they were dealt
 * @param pot     all chips awarded, after any uncalled bet went back to its owner
 * @param pots    the main pot first, then each side pot
 * @param entries winners first, then the other hands shown from strongest to weakest, then
 *                the seats that folded
 */
public record HandResult(
    int handNumber, List<Card> board, int pot, List<Pot> pots, List<Entry> entries) {

  /** One pot and the seats that shared it. */
  public record Pot(int amount, List<String> winnerIds) {
  }

  /**
   * @param shown     false for a fold, and for a winner nobody called
   * @param cards     the two hole cards, when shown
   * @param handRank  the category of the hand, when shown
   * @param bestCards the five cards making the hand, when shown
   * @param won       chips collected from the pots
   * @param chips     net result of the hand: chips won minus chips put in
   */
  public record Entry(
      String playerId,
      String name,
      boolean bot,
      boolean folded,
      boolean shown,
      List<Card> cards,
      HandRank handRank,
      List<Card> bestCards,
      boolean winner,
      int won,
      int chips) {
  }
}
