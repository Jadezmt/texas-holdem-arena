package com.cardarena.engine.exception;

/** Thrown when the deck holds fewer cards than a deal asks for. */
public class NoEnoughCardsException extends RuntimeException {

  public NoEnoughCardsException(String message) {
    super(message);
  }
}
