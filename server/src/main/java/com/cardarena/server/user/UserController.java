package com.cardarena.server.user;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.ApiException;
import com.cardarena.server.leaderboard.LeaderboardService;
import com.cardarena.server.wallet.WalletService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {

  private final UserRepository users;
  private final LeaderboardService leaderboard;
  private final WalletService wallet;

  public UserController(UserRepository users, LeaderboardService leaderboard,
      WalletService wallet) {
    this.users = users;
    this.leaderboard = leaderboard;
    this.wallet = wallet;
  }

  /** The signed-in player's profile, including their leaderboard rank and chip balance. */
  @GetMapping("/me")
  public UserProfile me(@AuthenticationPrincipal Jwt jwt) {
    AuthUser auth = AuthUser.from(jwt);
    User user = users.findById(auth.id())
        .orElseThrow(() -> ApiException.unauthorized("This account no longer exists"));
    return UserProfile.of(user, leaderboard.rankOf(user.getId()), wallet.balance(user.getId()));
  }
}
