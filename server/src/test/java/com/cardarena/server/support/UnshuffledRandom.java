package com.cardarena.server.support;

import java.util.Random;

/**
 * A "random" source that makes {@link java.util.Collections#shuffle} leave a list exactly
 * as it was, so tests can know every card that will be dealt.
 *
 * <p>An unshuffled deck runs clubs, diamonds, hearts, spades, each from two up to ace.
 * Dealing five cards a seat therefore gives:
 * <pre>
 *   seat 0: ♣2 ♣3 ♣4 ♣5 ♣6      seat 3: ♦4 ♦5 ♦6 ♦7 ♦8
 *   seat 1: ♣7 ♣8 ♣9 ♣10 ♣J     seat 4: ♦9 ♦10 ♦J ♦Q ♦K
 *   seat 2: ♣Q ♣K ♣A ♦2 ♦3      seat 5: ♦A ♥2 ♥3 ♥4 ♥5
 * </pre>
 */
public class UnshuffledRandom extends Random {

  @Override
  public int nextInt(int bound) {
    // The shuffle swaps element i-1 with element nextInt(i); returning i-1 swaps it with itself.
    return bound - 1;
  }
}
