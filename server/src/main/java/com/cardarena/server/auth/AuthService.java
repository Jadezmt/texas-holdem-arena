package com.cardarena.server.auth;

import com.cardarena.server.auth.AuthDtos.AuthResponse;
import com.cardarena.server.auth.AuthDtos.LoginRequest;
import com.cardarena.server.auth.AuthDtos.RegisterRequest;
import com.cardarena.server.common.ApiException;
import com.cardarena.server.leaderboard.LeaderboardService;
import com.cardarena.server.user.User;
import com.cardarena.server.user.UserProfile;
import com.cardarena.server.user.UserRepository;
import com.cardarena.server.wallet.WalletService;
import java.time.Clock;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final TokenService tokens;
  private final LeaderboardService leaderboard;
  private final WalletService wallet;
  private final Clock clock;
  /** Compared against when the username is unknown, so both failures cost one hash check. */
  private final String decoyHash;

  public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens,
      LeaderboardService leaderboard, WalletService wallet, Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.tokens = tokens;
    this.leaderboard = leaderboard;
    this.wallet = wallet;
    this.clock = clock;
    this.decoyHash = passwordEncoder.encode("decoy-password-never-matches");
  }

  @Transactional
  public AuthResponse register(RegisterRequest request) {
    String username = request.username().trim();
    if (users.existsByUsernameIgnoreCase(username)) {
      throw ApiException.conflict("That username is taken");
    }
    try {
      User user = users.saveAndFlush(
          new User(username, passwordEncoder.encode(request.password()), clock.instant()));
      // Same transaction as the account: a player can never exist without a wallet.
      long chips = wallet.open(user.getId());
      return new AuthResponse(tokens.issue(user), UserProfile.of(user, null, chips));
    } catch (DataIntegrityViolationException e) {
      // Lost a race with another registration; the unique index is the source of truth.
      throw ApiException.conflict("That username is taken");
    }
  }

  @Transactional(readOnly = true)
  public AuthResponse login(LoginRequest request) {
    Optional<User> found = users.findByUsernameIgnoreCase(request.username().trim());
    String hash = found.map(User::getPasswordHash).orElse(decoyHash);
    boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
    if (found.isEmpty() || !passwordMatches) {
      throw ApiException.unauthorized("Wrong username or password");
    }
    User user = found.get();
    return new AuthResponse(tokens.issue(user), UserProfile.of(
        user, leaderboard.rankOf(user.getId()), wallet.balance(user.getId())));
  }
}
