package com.cardarena.server.support;

import java.lang.reflect.Type;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** A test double for a browser tab: one authenticated STOMP session over a real WebSocket. */
public final class StompPlayer implements AutoCloseable {

  private static final long TIMEOUT_SECONDS = 10;

  private final WebSocketStompClient client;
  private final StompSession session;

  private StompPlayer(WebSocketStompClient client, StompSession session) {
    this.client = client;
    this.session = session;
  }

  public static StompPlayer connect(int port, String token) throws Exception {
    WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    client.setMessageConverter(new JacksonJsonMessageConverter());
    StompHeaders connectHeaders = new StompHeaders();
    if (token != null) {
      connectHeaders.add("Authorization", "Bearer " + token);
    }
    StompSession session = client
        .connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
            connectHeaders, new StompSessionHandlerAdapter() {
            })
        .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    return new StompPlayer(client, session);
  }

  /** Subscribes and returns a queue that receives every message, converted to {@code type}. */
  public <T> Inbox<T> subscribe(String destination, Class<T> type) {
    BlockingQueue<T> queue = new LinkedBlockingQueue<>();
    subscribe(destination, type, queue::add);
    return new Inbox<>(destination, queue);
  }

  /** Subscribes and hands every message, converted to {@code type}, to the listener. */
  public <T> void subscribe(String destination, Class<T> type, Consumer<T> listener) {
    session.subscribe(destination, new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return type;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        listener.accept(type.cast(payload));
      }
    });
  }

  public void send(String destination, Object payload) {
    session.send(destination, payload);
  }

  @Override
  public void close() {
    if (session.isConnected()) {
      session.disconnect();
    }
    client.stop();
  }

  /** Messages received on one subscription. */
  public record Inbox<T>(String destination, BlockingQueue<T> queue) {

    /** Waits for the next message that matches, discarding earlier ones. */
    public T awaitMatching(Predicate<T> condition) throws InterruptedException {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
      while (true) {
        long remaining = deadline - System.nanoTime();
        T next = remaining <= 0 ? null : queue.poll(remaining, TimeUnit.NANOSECONDS);
        if (next == null) {
          throw new AssertionError("Timed out waiting for a matching message on " + destination);
        }
        if (condition.test(next)) {
          return next;
        }
      }
    }

    public T await() throws InterruptedException {
      return awaitMatching(message -> true);
    }
  }
}
