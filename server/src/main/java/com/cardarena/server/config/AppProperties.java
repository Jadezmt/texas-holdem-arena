package com.cardarena.server.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Application settings bound from {@code app.*}. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Valid @NotNull Jwt jwt, @Valid @DefaultValue Cors cors) {

  /**
   * @param secret HMAC-SHA256 signing key; at least 32 bytes
   * @param ttl    lifetime of an issued access token
   */
  public record Jwt(
      @NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
      @NotNull @DefaultValue("24h") Duration ttl) {
  }

  /** @param allowedOrigins browser origins allowed to call the API and open WebSockets */
  public record Cors(@DefaultValue("http://localhost:5173") List<String> allowedOrigins) {
  }
}
