package com.cardarena.server.game.model;

/** Phases of a room. A match cycles PLAYING -> SHOWDOWN once per hand. */
public enum RoomStatus {
  /** Players gather; the host can add bots and start a match. */
  WAITING,
  /** A hand is in progress: seats are betting, or an all-in board is being run out. */
  PLAYING,
  /** The hand is settled and its result is on screen before the next deal. */
  SHOWDOWN
}
