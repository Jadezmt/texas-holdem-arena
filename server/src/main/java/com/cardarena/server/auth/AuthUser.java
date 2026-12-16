package com.cardarena.server.auth;

import com.cardarena.server.common.ApiException;
import java.security.Principal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The authenticated caller, as carried by a verified access token. */
public record AuthUser(long id, String username) {

  public static AuthUser from(Jwt jwt) {
    if (jwt == null) {
      throw ApiException.unauthorized("Not signed in");
    }
    try {
      return new AuthUser(Long.parseLong(jwt.getSubject()), jwt.getClaimAsString("username"));
    } catch (NumberFormatException e) {
      throw ApiException.unauthorized("Malformed token");
    }
  }

  /** For STOMP handlers, where the session's user is exposed as a plain {@link Principal}. */
  public static AuthUser from(Principal principal) {
    if (principal instanceof JwtAuthenticationToken token) {
      return from(token.getToken());
    }
    throw ApiException.unauthorized("Not signed in");
  }
}
