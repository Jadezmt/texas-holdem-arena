package com.cardarena.server.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * STOMP over WebSocket.
 *
 * <ul>
 *   <li>{@code /topic/lobby} - open rooms, broadcast to everyone</li>
 *   <li>{@code /topic/rooms/{code}} - public state of one room</li>
 *   <li>{@code /topic/rooms/{code}/chat} - room chat</li>
 *   <li>{@code /user/queue/hand} - the caller's own cards; never broadcast</li>
 *   <li>{@code /user/queue/wallet} - the caller's chip balance, whenever it changes</li>
 *   <li>{@code /user/queue/errors} - rejected commands</li>
 *   <li>{@code /app/rooms/{code}/play}, {@code /fold}, {@code /chat} - client commands</li>
 * </ul>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private static final long HEARTBEAT_MS = 10_000;

  private final AppProperties properties;
  private final StompAuthChannelInterceptor authInterceptor;
  private final TaskScheduler heartbeatScheduler;

  public WebSocketConfig(
      AppProperties properties,
      StompAuthChannelInterceptor authInterceptor,
      @Qualifier("stompHeartbeatScheduler") TaskScheduler heartbeatScheduler) {
    this.properties = properties;
    this.authInterceptor = authInterceptor;
    this.heartbeatScheduler = heartbeatScheduler;
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws")
        .setAllowedOrigins(properties.cors().allowedOrigins().toArray(String[]::new));
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.enableSimpleBroker("/topic", "/queue")
        .setHeartbeatValue(new long[] {HEARTBEAT_MS, HEARTBEAT_MS})
        .setTaskScheduler(heartbeatScheduler);
    registry.setApplicationDestinationPrefixes("/app");
    registry.setUserDestinationPrefix("/user");
    // Room snapshots are versioned, but keeping publish order avoids needless client work.
    registry.setPreservePublishOrder(true);
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(authInterceptor);
  }

  @Override
  public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
    registration.setMessageSizeLimit(16 * 1024);
    registration.setSendBufferSizeLimit(512 * 1024);
    registration.setSendTimeLimit(15_000);
  }
}
