package com.cardarena.server.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Tunable game timings and limits, bound from {@code game.*}.
 *
 * @param turnTimeout        how long a player has to act on their turn; then the server
 *                           checks for them if that is free, and otherwise folds
 * @param showdownDuration   how long a hand's result stays on screen before the next deal
 * @param uncontestedDuration
 *                           the same pause when the hand ended with everyone folding,
 *                           which leaves nothing to read
 * @param runoutDelay        pause before each remaining street when a board is dealt out
 *                           with the players all-in
 * @param botDelayMin        shortest time a bot "thinks" before acting
 * @param botDelayMax        longest time a bot "thinks" before acting
 * @param disconnectGrace    how long a disconnected player keeps their seat in a waiting
 *                           room, and how long a match waits before playing their turns
 *                           for them
 * @param idleRoomTimeout    how long a waiting room with nobody connected is kept alive
 * @param maxRooms           upper bound on concurrently open rooms
 */
@Validated
@ConfigurationProperties(prefix = "game")
public record GameProperties(
    @NotNull @DefaultValue("25s") Duration turnTimeout,
    @NotNull @DefaultValue("7s") Duration showdownDuration,
    @NotNull @DefaultValue("3s") Duration uncontestedDuration,
    @NotNull @DefaultValue("1500ms") Duration runoutDelay,
    @NotNull @DefaultValue("700ms") Duration botDelayMin,
    @NotNull @DefaultValue("1800ms") Duration botDelayMax,
    @NotNull @DefaultValue("20s") Duration disconnectGrace,
    @NotNull @DefaultValue("5m") Duration idleRoomTimeout,
    @Min(1) @DefaultValue("200") int maxRooms) {
}
