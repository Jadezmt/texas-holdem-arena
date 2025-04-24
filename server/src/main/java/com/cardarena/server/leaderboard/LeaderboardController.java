package com.cardarena.server.leaderboard;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/leaderboard")
public class LeaderboardController {

  private final LeaderboardService leaderboard;

  public LeaderboardController(LeaderboardService leaderboard) {
    this.leaderboard = leaderboard;
  }

  /** Public: the top-rated players. */
  @GetMapping
  @SecurityRequirements
  public List<LeaderboardEntry> top(
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
    return leaderboard.top(limit);
  }
}
