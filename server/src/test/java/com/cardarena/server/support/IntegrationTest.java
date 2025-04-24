package com.cardarena.server.support;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base for tests that boot the whole application on a random port and talk to it the way a
 * browser does: over HTTP and WebSocket.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
public abstract class IntegrationTest {

  private static final AtomicInteger SEQUENCE = new AtomicInteger();

  @Value("${local.server.port}")
  protected int port;

  @Autowired
  protected JsonMapper json;

  @Autowired
  protected JdbcClient jdbc;

  /** A signed-in test user. */
  public record Account(long id, String username, String token) {
  }

  /** An HTTP response with its body parsed as JSON (or {@code null} when empty). */
  public record Response(int status, JsonNode body) {
  }

  /** One row of a player's chip ledger. */
  public record LedgerRow(String type, String reference, long amount, long balanceAfter,
      String memo) {
  }

  /** The player's ledger, oldest first, read straight from the database. */
  protected List<LedgerRow> ledgerOf(long userId) {
    return jdbc.sql("""
            select type, reference, amount, balance_after, memo
            from chip_transactions where user_id = :userId order by id
            """)
        .param("userId", userId)
        .query((rs, rowNum) -> new LedgerRow(rs.getString("type"), rs.getString("reference"),
            rs.getLong("amount"), rs.getLong("balance_after"), rs.getString("memo")))
        .list();
  }

  /** The player's stored balance, read straight from the database. */
  protected long balanceOf(long userId) {
    return jdbc.sql("select balance from wallets where user_id = :userId")
        .param("userId", userId).query(Long.class).single();
  }

  protected String baseUrl() {
    return "http://localhost:" + port;
  }

  /** Registers a fresh user with a unique name. */
  protected Account register(String prefix) {
    String username = prefix + "_" + Long.toString(System.nanoTime() % 1_000_000, 36)
        + SEQUENCE.incrementAndGet();
    Response response = post("/api/auth/register", null,
        Map.of("username", username, "password", "correct-horse"));
    if (response.status() != 201) {
      throw new IllegalStateException("Registration failed: " + response);
    }
    return new Account(response.body().get("user").get("id").asLong(), username,
        response.body().get("token").asString());
  }

  protected Response get(String path, String token) {
    return exchange(client(token).get().uri(path));
  }

  protected Response post(String path, String token, Object body) {
    RestClient.RequestBodySpec spec = client(token).post().uri(path);
    if (body != null) {
      spec.contentType(MediaType.APPLICATION_JSON).body(body);
    }
    return exchange(spec);
  }

  protected Response delete(String path, String token) {
    return exchange(client(token).delete().uri(path));
  }

  private RestClient client(String token) {
    RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl())
        // Tests assert on status codes themselves, so no status is treated as an exception.
        .defaultStatusHandler(status -> true, (request, response) -> {
        });
    if (token != null) {
      builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
    return builder.build();
  }

  private Response exchange(RestClient.RequestHeadersSpec<?> spec) {
    ResponseEntity<String> entity = spec.retrieve().toEntity(String.class);
    String body = entity.getBody();
    return new Response(entity.getStatusCode().value(),
        body == null || body.isBlank() ? null : json.readTree(body));
  }
}
