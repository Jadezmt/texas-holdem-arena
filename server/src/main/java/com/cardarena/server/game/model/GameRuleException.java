package com.cardarena.server.game.model;

/** A command the game rules do not allow in the room's current state. */
public class GameRuleException extends RuntimeException {

  public GameRuleException(String message) {
    super(message);
  }
}
