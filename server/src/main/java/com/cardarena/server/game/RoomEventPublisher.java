package com.cardarena.server.game;

import com.cardarena.server.game.dto.GameRequests.ChatMessage;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSummary;
import java.util.List;

/**
 * Outbound port for everything players see in real time. The game logic depends on this
 * interface only, so it can be exercised in tests without a message broker.
 */
public interface RoomEventPublisher {

  /** Broadcasts a room's public state to everyone watching it. */
  void roomUpdated(RoomSnapshot snapshot);

  /** Sends one player their private cards. */
  void handUpdated(long userId, HandView hand);

  /** Broadcasts the list of open rooms to the lobby. */
  void lobbyUpdated(List<RoomSummary> rooms);

  void chat(String roomCode, ChatMessage message);

  /** Tells one player their chip balance changed. */
  void walletUpdated(long userId, long balance);
}
