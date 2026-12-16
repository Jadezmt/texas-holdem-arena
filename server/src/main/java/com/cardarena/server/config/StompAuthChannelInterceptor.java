package com.cardarena.server.config;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP sessions and limits what a client may subscribe to.
 *
 * <p>The JWT arrives in the {@code Authorization} header of the CONNECT frame. Once verified,
 * the user is bound to the WebSocket session, which is what routes {@code /user/queue/*}
 * messages - such as a player's private hand - to that player alone.
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

  private static final String BEARER = "Bearer ";

  private final JwtDecoder jwtDecoder;

  public StompAuthChannelInterceptor(JwtDecoder jwtDecoder) {
    this.jwtDecoder = jwtDecoder;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor == null || accessor.getCommand() == null) {
      return message;
    }
    switch (accessor.getCommand()) {
      case CONNECT -> accessor.setUser(authenticate(accessor));
      case SUBSCRIBE -> requireAllowedSubscription(accessor);
      case SEND -> requireUser(accessor);
      default -> {
        // Heartbeats, acks and disconnects need no checks.
      }
    }
    return message;
  }

  private JwtAuthenticationToken authenticate(StompHeaderAccessor accessor) {
    String header = accessor.getFirstNativeHeader("Authorization");
    if (header == null || !header.startsWith(BEARER)) {
      throw new MessageDeliveryException("Missing bearer token");
    }
    try {
      Jwt jwt = jwtDecoder.decode(header.substring(BEARER.length()).trim());
      return new JwtAuthenticationToken(jwt);
    } catch (JwtException e) {
      throw new MessageDeliveryException("Invalid or expired token");
    }
  }

  /**
   * Clients may only subscribe to public topics and to their own user queues. Without this a
   * client could try to subscribe directly to another session's resolved queue name.
   */
  private void requireAllowedSubscription(StompHeaderAccessor accessor) {
    requireUser(accessor);
    String destination = accessor.getDestination();
    if (destination == null
        || !(destination.startsWith("/topic/") || destination.startsWith("/user/queue/"))) {
      throw new MessageDeliveryException("Subscription not allowed: " + destination);
    }
  }

  private void requireUser(StompHeaderAccessor accessor) {
    if (accessor.getUser() == null) {
      throw new MessageDeliveryException("Not authenticated");
    }
  }
}
