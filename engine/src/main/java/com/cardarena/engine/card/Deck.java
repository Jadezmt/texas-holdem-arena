package com.cardarena.engine.card;

import com.cardarena.engine.exception.NoEnoughCardsException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A standard 52-card deck. Not thread-safe: each hand owns its own deck.
 */
public class Deck {

  public static final int SIZE = CardSuit.values().length * CardRank.values().length;

  private final List<Card> cards = new ArrayList<>(SIZE);

  /** Creates a full deck in a fixed, unshuffled order. */
  public Deck() {
    initDeck();
  }

  /**
   * A deck holding exactly the given cards, dealt from the first one on. Lets a test (or a
   * replay) decide every card that will come off the top.
   *
   * @throws IllegalArgumentException if a card appears twice
   */
  public static Deck of(List<Card> order) {
    if (new java.util.HashSet<>(order).size() != order.size()) {
      throw new IllegalArgumentException("A deck cannot hold the same card twice");
    }
    Deck deck = new Deck();
    deck.cards.clear();
    deck.cards.addAll(order);
    return deck;
  }

  /** Resets the deck to all 52 cards in a fixed order. */
  public final void initDeck() {
    cards.clear();
    for (CardSuit suit : CardSuit.values()) {
      for (CardRank rank : CardRank.values()) {
        cards.add(new Card(suit, rank));
      }
    }
  }

  /**
   * Shuffles the remaining cards using the given source of randomness. The server passes a
   * {@link java.security.SecureRandom} so deals cannot be predicted; tests pass a seeded
   * {@link Random} so deals can be reproduced.
   */
  public void shuffle(Random random) {
    Collections.shuffle(cards, random);
  }

  /**
   * Removes and returns the top {@code n} cards.
   *
   * @throws NoEnoughCardsException if fewer than {@code n} cards remain
   */
  public List<Card> deal(int n) {
    if (n < 0) {
      throw new IllegalArgumentException("Cannot deal a negative number of cards: " + n);
    }
    if (cards.size() < n) {
      throw new NoEnoughCardsException(
          "Cannot deal " + n + " cards: only " + cards.size() + " left in the deck");
    }
    List<Card> top = cards.subList(0, n);
    List<Card> dealt = new ArrayList<>(top);
    top.clear();
    return dealt;
  }

  public boolean isEmpty() {
    return cards.isEmpty();
  }

  public int size() {
    return cards.size();
  }

  @Override
  public String toString() {
    return "Deck" + cards;
  }
}
