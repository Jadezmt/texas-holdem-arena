package com.cardarena.server.leaderboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cardarena.server.user.User;
import com.cardarena.server.user.UserRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

/** What the leaderboard does when Redis is down. The happy path is covered end to end. */
class LeaderboardServiceTest {

  private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
  private final UserRepository users = mock(UserRepository.class);
  private final LeaderboardService leaderboard = new LeaderboardService(redis, users);

  @BeforeEach
  @SuppressWarnings("unchecked")
  void redisIsDown() {
    ZSetOperations<String, String> zset = mock(ZSetOperations.class);
    RedisConnectionFailureException down = new RedisConnectionFailureException("connection refused");
    when(redis.opsForZSet()).thenReturn(zset);
    when(redis.hasKey(anyString())).thenThrow(down);
    when(zset.reverseRangeWithScores(anyString(), anyLong(), anyLong())).thenThrow(down);
    when(zset.reverseRank(anyString(), any())).thenThrow(down);
    when(zset.add(anyString(), anyString(), org.mockito.ArgumentMatchers.anyDouble()))
        .thenThrow(down);
  }

  @Test
  void topPlayersAreServedFromTheDatabase() {
    User first = player(7, "grace", 1180);
    User second = player(3, "alan", 1040);
    when(users.findRanked(any(Pageable.class))).thenReturn(List.of(first, second));

    List<LeaderboardEntry> top = leaderboard.top(10);

    assertThat(top).extracting(LeaderboardEntry::rank).containsExactly(1, 2);
    assertThat(top).extracting(LeaderboardEntry::username).containsExactly("grace", "alan");
    assertThat(top).extracting(LeaderboardEntry::rating).containsExactly(1180, 1040);
  }

  @Test
  void rankLookupsAndUpdatesDegradeQuietly() {
    assertThat(leaderboard.rankOf(7)).isNull();
    assertThatCode(() -> leaderboard.updateRatings(Map.of(7L, 1200))).doesNotThrowAnyException();
    assertThatCode(leaderboard::rebuildIfMissing).doesNotThrowAnyException();
  }

  private static User player(long id, String username, int rating) {
    User user = mock(User.class);
    when(user.getId()).thenReturn(id);
    when(user.getUsername()).thenReturn(username);
    when(user.getRating()).thenReturn(rating);
    return user;
  }
}
