package com.cardarena.server.wallet;

/** A debit that would take a wallet below zero. Nothing in its batch is applied. */
public class InsufficientChipsException extends RuntimeException {

  private final long userId;
  private final long needed;
  private final long available;

  public InsufficientChipsException(long userId, long needed, long available) {
    super("User " + userId + " needs " + needed + " chips but has " + available);
    this.userId = userId;
    this.needed = needed;
    this.available = available;
  }

  public long userId() {
    return userId;
  }

  public long needed() {
    return needed;
  }

  public long available() {
    return available;
  }
}
