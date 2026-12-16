package com.cardarena.server.support;

import com.cardarena.server.game.RoomEventPublisher;
import com.cardarena.server.game.dto.GameRequests.ChatMessage;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSummary;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** An in-memory {@link RoomEventPublisher} that remembers everything it was asked to send. */
public class RecordingPublisher implements RoomEventPublisher {

  public final List<RoomSnapshot> snapshots = new CopyOnWriteArrayList<>();
  public final Map<Long, HandView> lastHandByUser = new ConcurrentHashMap<>();
  public final List<ChatMessage> chat = new CopyOnWriteArrayList<>();
  public final Map<Long, Long> lastBalanceByUser = new ConcurrentHashMap<>();
  public volatile List<RoomSummary> lobby = List.of();

  @Override
  public void roomUpdated(RoomSnapshot snapshot) {
    snapshots.add(snapshot);
  }

  @Override
  public void handUpdated(long userId, HandView hand) {
    lastHandByUser.put(userId, hand);
  }

  @Override
  public void lobbyUpdated(List<RoomSummary> rooms) {
    lobby = rooms;
  }

  @Override
  public void chat(String roomCode, ChatMessage message) {
    chat.add(message);
  }

  @Override
  public void walletUpdated(long userId, long balance) {
    lastBalanceByUser.put(userId, balance);
  }

  public RoomSnapshot last() {
    return snapshots.get(snapshots.size() - 1);
  }
}
