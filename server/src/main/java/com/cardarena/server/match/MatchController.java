package com.cardarena.server.match;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.PageResponse;
import com.cardarena.server.match.MatchDtos.MatchDetail;
import com.cardarena.server.match.MatchDtos.MatchSummary;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

  private final MatchService matches;

  public MatchController(MatchService matches) {
    this.matches = matches;
  }

  /** The signed-in player's finished matches, newest first. */
  @GetMapping
  public PageResponse<MatchSummary> myMatches(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
    return matches.history(AuthUser.from(jwt).id(), page, size);
  }

  /** Final standings and the full hand-by-hand log of one match. */
  @GetMapping("/{matchId}")
  public MatchDetail match(@PathVariable long matchId) {
    return matches.detail(matchId);
  }
}
