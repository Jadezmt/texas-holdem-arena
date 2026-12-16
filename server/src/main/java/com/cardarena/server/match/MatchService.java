package com.cardarena.server.match;

import com.cardarena.server.common.ApiException;
import com.cardarena.server.common.PageResponse;
import com.cardarena.server.game.model.HandResult;
import com.cardarena.server.game.model.MatchOutcome;
import com.cardarena.server.game.model.RatingChange;
import com.cardarena.server.game.model.Standing;
import com.cardarena.server.match.EloCalculator.Entrant;
import com.cardarena.server.match.MatchDtos.MatchDetail;
import com.cardarena.server.match.MatchDtos.MatchSummary;
import com.cardarena.server.match.MatchDtos.ParticipantView;
import com.cardarena.server.user.User;
import com.cardarena.server.user.UserRepository;
import com.cardarena.server.wallet.WalletService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MatchService {

  private static final TypeReference<List<HandResult>> HAND_LOG_TYPE = new TypeReference<>() {
  };

  private final MatchRepository matches;
  private final MatchParticipantRepository participants;
  private final UserRepository users;
  private final WalletService wallet;
  private final JsonMapper json;

  public MatchService(MatchRepository matches, MatchParticipantRepository participants,
      UserRepository users, WalletService wallet, JsonMapper json) {
    this.matches = matches;
    this.participants = participants;
    this.users = users;
    this.wallet = wallet;
    this.json = json;
  }

  /**
   * What recording a match changed, keyed by user id.
   *
   * @param balances each human player's chip balance after their payout
   */
  public record MatchRecord(Map<Long, RatingChange> ratingChanges, Map<Long, Long> balances) {
  }

  /**
   * Stores a finished match, updates every human player's rating and statistics, and pays
   * their chips back into their wallets - all in one transaction. Either the whole result
   * is recorded or none of it is, so a rating can never change without the chips moving, or
   * the other way round.
   */
  @Transactional
  public MatchRecord record(MatchOutcome outcome) {
    List<Long> userIds = outcome.standings().stream()
        .map(Standing::userId)
        .filter(Objects::nonNull)
        .toList();
    Map<Long, User> usersById = users.findAllById(userIds).stream()
        .collect(Collectors.toMap(User::getId, Function.identity()));

    // Ratings are read from the database, not from the room, so they are current even if
    // the room's copy was taken a while ago.
    List<Entrant> entrants = outcome.standings().stream()
        // Placement, not chips, is the result: it also tells apart the seats that lost
        // everything, by how long they lasted. A smaller placement is a better result.
        .map(s -> new Entrant(s.playerId(), ratingOf(s, usersById), -s.placement()))
        .toList();
    Map<String, Integer> deltas = EloCalculator.deltas(entrants);

    Match match = new Match(outcome.roomCode(), outcome.roomName(), outcome.hands(),
        outcome.bigBlind(), json.writeValueAsString(outcome.handLog()), outcome.startedAt(),
        outcome.finishedAt());
    Map<Long, RatingChange> changes = new HashMap<>();
    for (Standing standing : outcome.standings()) {
      User user = standing.userId() == null ? null : usersById.get(standing.userId());
      Integer before = null;
      Integer after = null;
      if (user != null) {
        before = user.getRating();
        after = before + deltas.getOrDefault(standing.playerId(), 0);
        user.recordMatch(after, standing.placement() == 1);
        changes.put(user.getId(), new RatingChange(before, after));
      }
      match.addParticipant(new MatchParticipant(user == null ? null : user.getId(),
          standing.name(), standing.bot(), standing.placement(), standing.netChips(),
          before, after));
    }
    matches.save(match);
    Map<Long, Long> balances = wallet.payout(outcome.matchKey(), outcome.payouts());
    return new MatchRecord(changes, balances);
  }

  private static int ratingOf(Standing standing, Map<Long, User> usersById) {
    User user = standing.userId() == null ? null : usersById.get(standing.userId());
    return user == null ? EloCalculator.BOT_RATING : user.getRating();
  }

  @Transactional(readOnly = true)
  public PageResponse<MatchSummary> history(long userId, int page, int size) {
    return PageResponse.of(
        participants.findByUserIdOrderByMatchIdDesc(userId, PageRequest.of(page, size)),
        MatchSummary::of);
  }

  @Transactional(readOnly = true)
  public MatchDetail detail(long matchId) {
    Match match = matches.findWithParticipantsById(matchId)
        .orElseThrow(() -> ApiException.notFound("Match not found"));
    // The log of a match from before Hold'em has another shape entirely; it is not parsed.
    List<HandResult> handLog = match.getVariant() == MatchVariant.HOLDEM
        ? json.readValue(match.getHandLog(), HAND_LOG_TYPE)
        : List.of();
    return new MatchDetail(match.getId(), match.getRoomName(), match.getStartedAt(),
        match.getFinishedAt(), match.getVariant(), match.getHands(), match.getBigBlind(),
        match.getParticipants().stream().map(ParticipantView::of).toList(), handLog);
  }
}
