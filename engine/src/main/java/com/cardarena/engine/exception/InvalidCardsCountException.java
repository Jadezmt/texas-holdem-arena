package com.cardarena.engine.exception;

/** Thrown when a hand does not contain the required number of cards. */
public class InvalidCardsCountException extends RuntimeException {

  public InvalidCardsCountException(String message) {
    super(message);
  }
}
