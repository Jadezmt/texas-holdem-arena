package com.cardarena.server.auth;

import com.cardarena.server.user.UserProfile;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request and response bodies of the auth endpoints. */
public final class AuthDtos {

  private AuthDtos() {
  }

  public record RegisterRequest(
      @NotBlank(message = "Choose a username")
      @Pattern(regexp = "^[A-Za-z0-9_]{3,16}$",
          message = "Usernames are 3-16 letters, digits or underscores")
      String username,
      @NotBlank(message = "Choose a password")
      @Size(min = 8, max = 72, message = "Passwords are 8-72 characters")
      String password) {
  }

  public record LoginRequest(
      @NotBlank(message = "Enter your username") @Size(max = 64) String username,
      @NotBlank(message = "Enter your password") @Size(max = 72) String password) {
  }

  public record AuthResponse(String token, UserProfile user) {
  }
}
