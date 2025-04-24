package com.cardarena.server.game.dto;

/**
 * The decision currently being asked for, and what the seat asked may legally do. Nothing
 * here is secret, so it is part of the public snapshot.
 *
 * @param actionId   changes every time a new decision is asked for; an action must echo it,
 *                   so a late or repeated message can never be applied to the wrong turn
 * @param playerId   whose turn it is
 * @param toCall     chips needed to stay in, already capped at the seat's stack; 0 means the
 *                   seat may check
 * @param canRaise   false when the seat cannot afford more than a call, when nobody is left
 *                   to answer a raise, or when betting was not reopened to it
 * @param minRaiseTo smallest legal total street bet for a bet or raise, capped at
 *                   {@code maxRaiseTo}
 * @param maxRaiseTo the seat's all-in: its street bet plus its stack
 */
public record TurnOptions(
    long actionId, String playerId, int toCall, boolean canRaise, int minRaiseTo,
    int maxRaiseTo) {
}
