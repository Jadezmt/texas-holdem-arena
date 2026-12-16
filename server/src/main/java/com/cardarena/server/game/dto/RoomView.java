package com.cardarena.server.game.dto;

/**
 * A room as seen by one caller: the public snapshot plus, if they are seated and a hand is
 * open, their own hand. Fetching this after (re)connecting restores the full client state.
 */
public record RoomView(RoomSnapshot room, HandView hand) {
}
