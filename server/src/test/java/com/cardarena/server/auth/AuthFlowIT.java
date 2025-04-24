package com.cardarena.server.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.cardarena.server.support.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuthFlowIT extends IntegrationTest {

  @Test
  void aNewPlayerCanRegisterSignInAndReadTheirProfile() {
    Account account = register("ana");

    Response me = get("/api/users/me", account.token());
    assertThat(me.status()).isEqualTo(200);
    assertThat(me.body().get("username").asString()).isEqualTo(account.username());
    assertThat(me.body().get("rating").asInt()).isEqualTo(1000);
    assertThat(me.body().get("chips").asLong()).as("every new player starts with 1,000 chips")
        .isEqualTo(1000);
    assertThat(me.body().get("rank").isNull()).isTrue();
    assertThat(me.body().has("passwordHash")).isFalse();

    Response login = post("/api/auth/login", null,
        Map.of("username", account.username().toUpperCase(), "password", "correct-horse"));
    assertThat(login.status()).isEqualTo(200);
    assertThat(login.body().get("user").get("chips").asLong()).isEqualTo(1000);
    assertThat(get("/api/users/me", login.body().get("token").asString()).status())
        .isEqualTo(200);
  }

  @Test
  void usernamesAreUniqueIgnoringCase() {
    Account account = register("ben");

    Response duplicate = post("/api/auth/register", null,
        Map.of("username", account.username().toUpperCase(), "password", "another-pass"));

    assertThat(duplicate.status()).isEqualTo(409);
    assertThat(duplicate.body().get("detail").asString()).contains("taken");
  }

  @Test
  void aWrongPasswordAndAnUnknownUserAreIndistinguishable() {
    Account account = register("cy");

    Response wrongPassword = post("/api/auth/login", null,
        Map.of("username", account.username(), "password", "not-the-password"));
    Response unknownUser = post("/api/auth/login", null,
        Map.of("username", "nobody_here", "password", "not-the-password"));

    assertThat(wrongPassword.status()).isEqualTo(401);
    assertThat(unknownUser.status()).isEqualTo(401);
    assertThat(wrongPassword.body().get("detail")).isEqualTo(unknownUser.body().get("detail"));
  }

  @Test
  void invalidRegistrationsAreRejectedWithFieldErrors() {
    Response response = post("/api/auth/register", null,
        Map.of("username", "no spaces!", "password", "short"));

    assertThat(response.status()).isEqualTo(400);
    assertThat(response.body().get("errors").has("username")).isTrue();
    assertThat(response.body().get("errors").has("password")).isTrue();
  }

  @Test
  void protectedEndpointsRequireAValidToken() {
    assertThat(get("/api/users/me", null).status()).isEqualTo(401);
    assertThat(get("/api/rooms", null).status()).isEqualTo(401);
    assertThat(get("/api/rooms", "not.a.token").status()).isEqualTo(401);
    Account account = register("dee");
    String tampered = account.token().substring(0, account.token().length() - 2) + "xx";
    assertThat(get("/api/users/me", tampered).status()).isEqualTo(401);
  }

  @Test
  void theLeaderboardAndHealthCheckArePublic() {
    assertThat(get("/api/leaderboard", null).status()).isEqualTo(200);
    assertThat(get("/actuator/health", null).body().get("status").asString()).isEqualTo("UP");
    assertThat(get("/api/leaderboard?limit=0", null).status()).isEqualTo(400);
  }
}
