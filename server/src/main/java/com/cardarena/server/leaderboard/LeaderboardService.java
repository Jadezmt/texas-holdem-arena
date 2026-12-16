package com.cardarena.server.leaderboard;

import com.cardarena.server.user.User;
import com.cardarena.server.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Service;

/**
 * Leaderboard backed by a Redis sorted set (member = user id, score = rating), which answers
 * "top N" and "what is my rank" in O(log n) without scanning the users table.
 *
 * <p>PostgreSQL stays the source of truth. The sorted set is a derived index: it is updated
 * after each match, rebuilt from the database when it is missing, and every read falls back
 * to a database query if Redis cannot be reached - so a Redis outage degrades the
 * leaderboard's speed, not the game.
 */
@Service
public class LeaderboardService {

  static final String KEY = "leaderboard:rating";
  private static final int REBUILD_BATCH = 1000;
  private static final Logger log = LoggerFactory.getLogger(LeaderboardService.class);

  private final StringRedisTemplate redis;
  private final UserRepository users;

  public LeaderboardService(StringRedisTemplate redis, UserRepository users) {
    this.redis = redis;
    this.users = users;
  }

  /** The highest rated players who have finished at least one match. */
  public List<LeaderboardEntry> top(int limit) {
    List<Long> ids;
    try {
      Set<TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(KEY, 0, limit - 1);
      ids = tuples == null
          ? List.of()
          : tuples.stream().map(t -> Long.valueOf(t.getValue())).toList();
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, serving leaderboard from the database: {}", e.getMessage());
      return rank(users.findRanked(PageRequest.of(0, limit)));
    }
    Map<Long, User> byId = users.findAllById(ids).stream()
        .collect(Collectors.toMap(User::getId, Function.identity()));
    return rank(ids.stream().map(byId::get).filter(u -> u != null).toList());
  }

  /** The player's 1-based leaderboard position, or {@code null} if they are unranked. */
  public Integer rankOf(long userId) {
    try {
      Long rank = redis.opsForZSet().reverseRank(KEY, String.valueOf(userId));
      return rank == null ? null : (int) (rank + 1);
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, rank lookup skipped: {}", e.getMessage());
      return null;
    }
  }

  /** Publishes new ratings after a match has been committed. */
  public void updateRatings(Map<Long, Integer> ratingsByUserId) {
    if (ratingsByUserId.isEmpty()) {
      return;
    }
    try {
      ratingsByUserId.forEach(
          (userId, rating) -> redis.opsForZSet().add(KEY, String.valueOf(userId), rating));
    } catch (DataAccessException e) {
      // The database already has the truth; the index is repaired by the next rebuild.
      log.warn("Redis unavailable, leaderboard index not updated: {}", e.getMessage());
    }
  }

  /** Builds the sorted set on startup if Redis does not have it (first run or flushed). */
  @EventListener(ApplicationReadyEvent.class)
  public void rebuildIfMissing() {
    try {
      if (Boolean.TRUE.equals(redis.hasKey(KEY))) {
        return;
      }
      int page = 0;
      int indexed = 0;
      List<User> batch;
      do {
        batch = users.findRanked(PageRequest.of(page++, REBUILD_BATCH));
        for (User user : batch) {
          redis.opsForZSet().add(KEY, String.valueOf(user.getId()), user.getRating());
        }
        indexed += batch.size();
      } while (batch.size() == REBUILD_BATCH);
      log.info("Rebuilt leaderboard index with {} players", indexed);
    } catch (DataAccessException e) {
      log.warn("Redis unavailable at startup, leaderboard will read from the database: {}",
          e.getMessage());
    }
  }

  private static List<LeaderboardEntry> rank(List<User> ordered) {
    List<LeaderboardEntry> entries = new ArrayList<>(ordered.size());
    for (User user : ordered) {
      entries.add(new LeaderboardEntry(entries.size() + 1, user.getId(), user.getUsername(),
          user.getRating(), user.getGamesPlayed(), user.getGamesWon()));
    }
    return entries;
  }
}
