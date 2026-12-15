package com.cardarena.engine.exception;

/** Thrown when a hand is evaluated without any cards. */
public class EmptyHandException extends RuntimeException {

  public EmptyHandException(String message) {
    super(message);
  }
}
