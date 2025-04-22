package com.cardarena.engine.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cardarena.engine.exception.NoEnoughCardsException;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class DeckTest {

  @Test
  void aNewDeckHasFiftyTwoDistinctCards() {
    Deck deck = new Deck();
    List<Card> all = deck.deal(Deck.SIZE);
    assertEquals(52, all.size());
    assertEquals(52, new HashSet<>(all).size());
    assertTrue(deck.isEmpty());
  }

  @Test
  void dealingRemovesCardsFromTheDeck() {
    Deck deck = new Deck();
    List<Card> first = deck.deal(5);
    List<Card> second = deck.deal(5);
    assertEquals(42, deck.size());
    assertTrue(first.stream().noneMatch(second::contains), "No card is dealt twice");
  }

  @Test
  void dealingMoreCardsThanRemainFails() {
    Deck deck = new Deck();
    deck.deal(50);
    assertThrows(NoEnoughCardsException.class, () -> deck.deal(3));
    assertEquals(2, deck.size(), "A failed deal leaves the deck untouched");
    assertThrows(IllegalArgumentException.class, () -> deck.deal(-1));
  }

  @Test
  void shufflingIsReproducibleForASeedAndChangesTheOrder() {
    Deck a = new Deck();
    Deck b = new Deck();
    a.shuffle(new Random(7));
    b.shuffle(new Random(7));
    List<Card> dealtA = a.deal(Deck.SIZE);
    assertEquals(dealtA, b.deal(Deck.SIZE));
    assertNotEquals(new Deck().deal(Deck.SIZE), dealtA);
  }

  @Test
  void aStackedDeckDealsItsCardsInOrder() {
    Card first = new Card(CardSuit.SPADES, CardRank.ACE);
    Card second = new Card(CardSuit.HEARTS, CardRank.TWO);
    Deck deck = Deck.of(List.of(first, second));
    assertEquals(List.of(first), deck.deal(1));
    assertEquals(List.of(second), deck.deal(1));
    assertTrue(deck.isEmpty());
    assertThrows(IllegalArgumentException.class, () -> Deck.of(List.of(first, first)));
  }
}
