package com.cardarena.server.auth;

import com.cardarena.server.config.AppProperties;
import com.cardarena.server.user.User;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Issues HMAC-signed access tokens. The subject is the user id; the name is a claim. */
@Service
public class TokenService {

  static final String ISSUER = "card-arena";

  private final JwtEncoder encoder;
  private final AppProperties properties;
  private final Clock clock;

  public TokenService(JwtEncoder encoder, AppProperties properties, Clock clock) {
    this.encoder = encoder;
    this.properties = properties;
    this.clock = clock;
  }

  public String issue(User user) {
    Instant now = clock.instant();
    JwtClaimsSet claims = JwtClaimsSet.builder()
        .issuer(ISSUER)
        .subject(String.valueOf(user.getId()))
        .claim("username", user.getUsername())
        .issuedAt(now)
        .expiresAt(now.plus(properties.jwt().ttl()))
        .build();
    JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
    return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }
}
