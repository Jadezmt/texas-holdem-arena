package com.cardarena.server.game;

import com.cardarena.server.game.dto.GameRequests.ChatMessage;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSummary;
import com.cardarena.server.wallet.WalletDtos.WalletBalance;
import java.util.List;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/** Publishes game events over STOMP. */
@Component
public class StompRoomEventPublisher implements RoomEventPublisher {

  public static final String LOBBY_TOPIC = "/topic/lobby";
  public static final String HAND_QUEUE = "/queue/hand";
  public static final String WALLET_QUEUE = "/queue/wallet";

  private final SimpMessagingTemplate messaging;

  public StompRoomEventPublisher(SimpMessagingTemplate messaging) {
    this.messaging = messaging;
  }

  public static String roomTopic(String code) {
    return "/topic/rooms/" + code;
  }

  @Override
  public void roomUpdated(RoomSnapshot snapshot) {
    messaging.convertAndSend(roomTopic(snapshot.code()), snapshot);
  }

  @Override
  public void handUpdated(long userId, HandView hand) {
    // Resolved to the sessions of this user only; other players never receive it.
    messaging.convertAndSendToUser(String.valueOf(userId), HAND_QUEUE, hand);
  }

  @Override
  public void lobbyUpdated(List<RoomSummary> rooms) {
    messaging.convertAndSend(LOBBY_TOPIC, rooms);
  }

  @Override
  public void chat(String roomCode, ChatMessage message) {
    messaging.convertAndSend(roomTopic(roomCode) + "/chat", message);
  }

  @Override
  public void walletUpdated(long userId, long balance) {
    messaging.convertAndSendToUser(
        String.valueOf(userId), WALLET_QUEUE, new WalletBalance(balance));
  }
}
