package com.cardarena.server.game.model;

/**
 * The most recent thing a seat did on the current street.
 *
 * @param amount the seat's total bet on the street after the action; 0 for a fold or check
 */
public record SeatAction(ActionType type, int amount) {
}
