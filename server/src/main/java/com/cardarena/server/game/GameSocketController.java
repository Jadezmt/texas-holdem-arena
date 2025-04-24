package com.cardarena.server.game;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.ApiException;
import com.cardarena.server.game.dto.GameRequests.ActionRequest;
import com.cardarena.server.game.dto.GameRequests.ChatRequest;
import com.cardarena.server.game.dto.GameRequests.ErrorMessage;

import com.cardarena.server.game.model.GameRuleException;
import jakarta.validation.Valid;
import java.security.Principal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

/**
 * In-game commands over STOMP. These are the high-frequency, latency-sensitive messages, so
 * they travel on the already-open socket; their effect comes back as a room snapshot.
 */
@Controller
public class GameSocketController {

  private static final Logger log = LoggerFactory.getLogger(GameSocketController.class);

  private final RoomService rooms;

  public GameSocketController(RoomService rooms) {
    this.rooms = rooms;
  }

  /** A player's move on their turn: fold, check, call or raise. */
  @MessageMapping("/rooms/{code}/action")
  public void act(@DestinationVariable String code, @Valid @Payload ActionRequest request,
      Principal principal) {
    rooms.act(code, AuthUser.from(principal), request.actionId(), request.type(),
        request.amount());
  }

  @MessageMapping("/rooms/{code}/chat")
  public void chat(@DestinationVariable String code, @Valid @Payload ChatRequest request,
      Principal principal) {
    rooms.chat(code, AuthUser.from(principal), request.text());
  }

  /** A rejected command is reported to the sender alone, on their private error queue. */
  @MessageExceptionHandler
  @SendToUser(destinations = "/queue/errors", broadcast = false)
  public ErrorMessage onError(Exception e) {
    if (e instanceof ApiException || e instanceof GameRuleException) {
      return new ErrorMessage(e.getMessage());
    }
    if (e instanceof MethodArgumentNotValidException invalid
        && invalid.getBindingResult() != null
        && invalid.getBindingResult().getFieldError() != null) {
      return new ErrorMessage(invalid.getBindingResult().getFieldError().getDefaultMessage());
    }
    if (e instanceof MethodArgumentNotValidException || e instanceof MessageConversionException) {
      return new ErrorMessage("That message could not be understood");
    }
    log.error("Unexpected error handling a STOMP message", e);
    return new ErrorMessage("Something went wrong. Please try again.");
  }
}
