package com.cardarena.server.support;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.CardRank;
import com.cardarena.engine.card.CardSuit;
import java.util.ArrayList;
import java.util.List;

/** Test shorthand for cards: {@code Cards.of("As Kd Th 9c 2s")}. */
public final class Cards {

  private Cards() {
  }

  public static List<Card> of(String text) {
    List<Card> cards = new ArrayList<>();
    if (text == null || text.isBlank()) {
      return cards;
    }
    for (String token : text.trim().split("\\s+")) {
      cards.add(card(token));
    }
    return cards;
  }

  public static Card card(String token) {
    String rank = token.substring(0, token.length() - 1);
    return new Card(suit(token.charAt(token.length() - 1)), rank(rank));
  }

  private static CardSuit suit(char c) {
    return switch (c) {
      case 'c' -> CardSuit.CLUBS;
      case 'd' -> CardSuit.DIAMONDS;
      case 'h' -> CardSuit.HEARTS;
      case 's' -> CardSuit.SPADES;
      default -> throw new IllegalArgumentException("Unknown suit " + c);
    };
  }

  private static CardRank rank(String s) {
    return switch (s) {
      case "A" -> CardRank.ACE;
      case "K" -> CardRank.KING;
      case "Q" -> CardRank.QUEEN;
      case "J" -> CardRank.JACK;
      case "T", "10" -> CardRank.TEN;
      default -> CardRank.values()[Integer.parseInt(s) - 2];
    };
  }
}
