package com.cardarena.server.game;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.game.dto.GameRequests.CreateRoomRequest;
import com.cardarena.server.game.dto.RoomSummary;
import com.cardarena.server.game.dto.RoomView;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Room management over REST. Commands that change who is seated or start a match are plain
 * request/response calls, so the caller gets a definite success or a clear error; the
 * resulting state change is also broadcast to everyone else over STOMP.
 */
@RestController
@RequestMapping("/api/rooms")
public class RoomController {

  private final RoomService rooms;

  public RoomController(RoomService rooms) {
    this.rooms = rooms;
  }

  @GetMapping
  public List<RoomSummary> list() {
    return rooms.listRooms();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public RoomView create(@AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody CreateRoomRequest request) {
    return rooms.create(AuthUser.from(jwt), request);
  }

  /** The room the caller is seated in, or 204 if they are not in one. */
  @GetMapping("/current")
  public ResponseEntity<RoomView> current(@AuthenticationPrincipal Jwt jwt) {
    return rooms.currentRoom(AuthUser.from(jwt))
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.noContent().build());
  }

  /** Public room state plus the caller's own hand, if they hold one. */
  @GetMapping("/{code}")
  public RoomView get(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    return rooms.view(code, AuthUser.from(jwt));
  }

  @PostMapping("/{code}/join")
  public RoomView join(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    return rooms.join(code, AuthUser.from(jwt));
  }

  @PostMapping("/{code}/leave")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void leave(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    rooms.leave(code, AuthUser.from(jwt));
  }

  /** Host only: starts a match with whoever is seated. */
  @PostMapping("/{code}/start")
  public RoomView start(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    return rooms.start(code, AuthUser.from(jwt));
  }

  /** Host only: fills an empty seat with a bot. */
  @PostMapping("/{code}/bots")
  public RoomView addBot(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    return rooms.addBot(code, AuthUser.from(jwt));
  }

  /** Host only: removes a bot from a waiting room. */
  @DeleteMapping("/{code}/bots/{playerId}")
  public RoomView removeBot(@AuthenticationPrincipal Jwt jwt, @PathVariable String code,
      @PathVariable String playerId) {
    return rooms.removeBot(code, playerId, AuthUser.from(jwt));
  }
}
