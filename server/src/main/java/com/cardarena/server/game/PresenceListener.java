package com.cardarena.server.game;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.ApiException;
import java.security.Principal;
import java.util.OptionalLong;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/** Translates WebSocket session lifecycle events into "player online / offline". */
@Component
public class PresenceListener {

  private final PresenceTracker presence;
  private final RoomService rooms;

  public PresenceListener(PresenceTracker presence, RoomService rooms) {
    this.presence = presence;
    this.rooms = rooms;
  }

  @EventListener
  public void onConnected(SessionConnectedEvent event) {
    String sessionId = StompHeaderAccessor.wrap(event.getMessage()).getSessionId();
    OptionalLong userId = userIdOf(event.getUser());
    if (userId.isPresent() && sessionId != null
        && presence.sessionOpened(userId.getAsLong(), sessionId)) {
      rooms.userCameOnline(userId.getAsLong());
    }
  }

  @EventListener
  public void onDisconnected(SessionDisconnectEvent event) {
    OptionalLong userId = userIdOf(event.getUser());
    if (userId.isPresent() && presence.sessionClosed(userId.getAsLong(), event.getSessionId())) {
      rooms.userWentOffline(userId.getAsLong());
    }
  }

  private static OptionalLong userIdOf(Principal principal) {
    if (principal == null) {
      return OptionalLong.empty();
    }
    try {
      return OptionalLong.of(AuthUser.from(principal).id());
    } catch (ApiException e) {
      return OptionalLong.empty();
    }
  }
}
