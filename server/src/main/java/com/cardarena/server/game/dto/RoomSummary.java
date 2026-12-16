package com.cardarena.server.game.dto;

import com.cardarena.server.game.model.RoomStatus;

/** One row of the lobby's room list. */
public record RoomSummary(
    String code,
    String name,
    String hostName,
    int players,
    int maxPlayers,
    int totalHands,
    int bigBlind,
    RoomStatus status) {
}
