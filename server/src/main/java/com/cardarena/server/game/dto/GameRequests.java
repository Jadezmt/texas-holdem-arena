package com.cardarena.server.game.dto;

import com.cardarena.server.game.model.ActionType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Client commands and the small messages that answer them. */
public final class GameRequests {

  private GameRequests() {
  }

  public record CreateRoomRequest(
      @NotBlank(message = "Give the room a name")
      @Size(max = 30, message = "Room names are at most 30 characters")
      String name,
      @Min(value = 2, message = "A room seats 2-6 players")
      @Max(value = 6, message = "A room seats 2-6 players")
      int maxPlayers,
      @Min(value = 3, message = "A match has 3-30 hands")
      @Max(value = 30, message = "A match has 3-30 hands")
      int totalHands,
      @Min(value = 2, message = "The big blind is an even number of chips from 2 to 200")
      @Max(value = 200, message = "The big blind is an even number of chips from 2 to 200")
      int bigBlind) {

    /** The small blind is half the big blind, so the big blind must divide evenly. */
    @AssertTrue(message = "The big blind is an even number of chips from 2 to 200")
    @JsonIgnore
    public boolean isBigBlindEven() {
      return bigBlind % 2 == 0;
    }
  }

  /**
   * A player's decision on their turn.
   *
   * @param actionId the {@code actionId} of the turn being answered
   * @param type     FOLD, CHECK, CALL or RAISE
   * @param amount   for a RAISE (which also covers the opening bet): the total street bet
   *                 to raise to. Ignored otherwise.
   */
  public record ActionRequest(
      long actionId,
      @NotNull(message = "Choose an action") ActionType type,
      Integer amount) {
  }

  public record ChatRequest(@NotBlank @Size(max = 200) String text) {
  }

  public record ChatMessage(String playerId, String name, String text, Instant sentAt) {
  }

  public record ErrorMessage(String message) {
  }
}
