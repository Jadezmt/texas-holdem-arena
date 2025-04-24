package com.cardarena.server.game;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Tracks which users have at least one live WebSocket session. A user with the game open in
 * two tabs is online until the last tab closes.
 */
@Component
public class PresenceTracker {

  private final Map<Long, Set<String>> sessionsByUser = new ConcurrentHashMap<>();

  /** @return {@code true} if this session brought the user online */
  public boolean sessionOpened(long userId, String sessionId) {
    boolean[] cameOnline = {false};
    sessionsByUser.compute(userId, (id, sessions) -> {
      Set<String> updated = sessions == null ? ConcurrentHashMap.newKeySet() : sessions;
      cameOnline[0] = updated.isEmpty();
      updated.add(sessionId);
      return updated;
    });
    return cameOnline[0];
  }

  /** @return {@code true} if this was the user's last session, i.e. they went offline */
  public boolean sessionClosed(long userId, String sessionId) {
    boolean[] wentOffline = {false};
    sessionsByUser.computeIfPresent(userId, (id, sessions) -> {
      boolean removed = sessions.remove(sessionId);
      wentOffline[0] = removed && sessions.isEmpty();
      return sessions.isEmpty() ? null : sessions;
    });
    return wentOffline[0];
  }

  public boolean isOnline(long userId) {
    return sessionsByUser.containsKey(userId);
  }

  public int onlineCount() {
    return sessionsByUser.size();
  }
}
