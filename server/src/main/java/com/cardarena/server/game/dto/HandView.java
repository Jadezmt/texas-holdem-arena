package com.cardarena.server.game.dto;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.hand.HandRank;
import java.util.List;

/**
 * A player's private cards for one hand. Only ever sent to that player, on the deal and
 * again whenever the board changes.
 *
 * @param cards     the two hole cards
 * @param handRank  the best hand they make with the board so far; {@code null} before the flop
 * @param bestCards the five cards making that hand; {@code null} before the flop
 */
public record HandView(
    String roomCode, int handNumber, List<Card> cards, HandRank handRank, List<Card> bestCards) {
}
