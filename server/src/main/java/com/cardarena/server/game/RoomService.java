package com.cardarena.server.game;

import com.cardarena.server.auth.AuthUser;
import com.cardarena.server.common.ApiException;
import com.cardarena.server.config.GameProperties;
import com.cardarena.server.game.dto.GameRequests.ChatMessage;
import com.cardarena.server.game.dto.GameRequests.CreateRoomRequest;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSummary;
import com.cardarena.server.game.dto.RoomView;
import com.cardarena.server.game.model.ActionType;
import com.cardarena.server.game.model.GameRoom;
import com.cardarena.server.game.model.MatchOutcome;
import com.cardarena.server.game.model.RoomStatus;
import com.cardarena.server.game.model.Seat;
import com.cardarena.server.leaderboard.LeaderboardService;
import com.cardarena.server.match.EloCalculator;
import com.cardarena.server.match.MatchService;
import com.cardarena.server.match.MatchService.MatchRecord;
import com.cardarena.server.user.User;
import com.cardarena.server.user.UserRepository;
import com.cardarena.server.wallet.InsufficientChipsException;
import com.cardarena.server.wallet.WalletService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

/**
 * Runs every live room: seating, the hand state machine, timers and bots.
 *
 * <h2>Concurrency model</h2>
 * Commands arrive on many threads at once - HTTP requests, STOMP frames, timers. Each room
 * has its own lock and every command runs to completion while holding it, so a room's state
 * only ever changes one step at a time while different rooms proceed fully in parallel.
 * Snapshots are published inside the lock, so they reach the broker in the same order the
 * changes happened.
 *
 * <p>Timers are never trusted to still be relevant when they fire. Each one remembers the
 * room's {@code phaseId} from when it was scheduled and does nothing if the room has since
 * moved on (for example because the player acted before their clock ran out). Players get
 * the same treatment: an action must quote the {@code actionId} of the turn it answers, so
 * a duplicate or late message cannot be applied to a later turn.
 *
 * <p>After every change {@link #advance} looks at where the room now stands - a seat to
 * act, an all-in board to run out, a settled hand - and sets up whatever comes next. The
 * rules themselves live in {@link GameRoom}; this class only decides <em>when</em>.
 *
 * <p>Room state lives in memory: it is short-lived, hot and cheap to lose, unlike match
 * results, which are written to PostgreSQL the moment a match ends.
 *
 * <h2>Chips</h2>
 * A match is played with chips that have left the players' wallets. The buy-in is taken
 * from every wallet in one transaction before the first card is dealt; the hands are then
 * settled in memory; and whatever stack each player has left goes back to their wallet
 * when the match ends, however it ends. Should the server stop in between, the wallet
 * service refunds the unreturned buy-ins on the next start.
 */
@Service
public class RoomService {

  private static final Logger log = LoggerFactory.getLogger(RoomService.class);
  private static final char[] CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
  private static final int CODE_LENGTH = 6;
  private static final int MAX_CHAT_LENGTH = 200;

  private final Map<String, GameRoom> rooms = new ConcurrentHashMap<>();
  /** Which room each user sits in. Claimed atomically, so a user can hold only one seat. */
  private final Map<Long, String> roomByUser = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();

  private final GameProperties properties;
  private final RoomEventPublisher events;
  private final TaskScheduler scheduler;
  private final MatchService matches;
  private final WalletService wallet;
  private final LeaderboardService leaderboard;
  private final UserRepository users;
  private final PresenceTracker presence;
  private final Clock clock;
  private final Counter matchesCompleted;
  private final Counter handsPlayed;

  public RoomService(GameProperties properties, RoomEventPublisher events,
      @Qualifier("gameTaskScheduler") TaskScheduler scheduler, MatchService matches,
      WalletService wallet, LeaderboardService leaderboard, UserRepository users,
      PresenceTracker presence, Clock clock, MeterRegistry meters) {
    this.properties = properties;
    this.events = events;
    this.scheduler = scheduler;
    this.matches = matches;
    this.wallet = wallet;
    this.leaderboard = leaderboard;
    this.users = users;
    this.presence = presence;
    this.clock = clock;
    this.matchesCompleted = Counter.builder("cardarena.matches.completed")
        .description("Matches played to the end").register(meters);
    this.handsPlayed = Counter.builder("cardarena.hands.played")
        .description("Hands settled").register(meters);
    Gauge.builder("cardarena.rooms.open", rooms, Map::size)
        .description("Rooms currently open").register(meters);
    Gauge.builder("cardarena.players.online", presence, PresenceTracker::onlineCount)
        .description("Users with a live WebSocket session").register(meters);
  }

  // --- Queries ---------------------------------------------------------------------------

  public List<RoomSummary> listRooms() {
    return rooms.values().stream()
        .sorted(Comparator.comparing(GameRoom::createdAt))
        .map(GameRoom::summary)
        .toList();
  }

  public RoomView view(String code, AuthUser user) {
    GameRoom room = requireRoom(code);
    return locked(room, () -> viewOf(room, user.id()));
  }

  /** The room the user currently sits in, if any. Lets a reloaded client find its game. */
  public Optional<RoomView> currentRoom(AuthUser user) {
    String code = roomByUser.get(user.id());
    GameRoom room = code == null ? null : rooms.get(code);
    if (room == null) {
      return Optional.empty();
    }
    return Optional.of(locked(room, () -> viewOf(room, user.id())));
  }

  // --- Seating ---------------------------------------------------------------------------

  public RoomView create(AuthUser user, CreateRoomRequest request) {
    User account = requireAccount(user);
    String code = newCode();
    claimSeat(user.id(), code);
    GameRoom room = new GameRoom(code, request.name().trim(), request.maxPlayers(),
        request.totalHands(), request.bigBlind(), clock.instant());
    room.lock().lock();
    try {
      if (rooms.size() >= properties.maxRooms()) {
        throw ApiException.unavailable("The server is full. Try again in a minute.");
      }
      room.addHuman(account.getId(), account.getUsername(), account.getRating(),
          presence.isOnline(account.getId()));
      if (rooms.putIfAbsent(code, room) != null) {
        throw ApiException.unavailable("Could not open a room. Please try again.");
      }
      publish(room);
      publishLobby();
      log.info("Room {} created by {}", code, account.getUsername());
      return viewOf(room, user.id());
    } catch (RuntimeException e) {
      rooms.remove(code, room);
      roomByUser.remove(user.id(), code);
      throw e;
    } finally {
      room.lock().unlock();
    }
  }

  public RoomView join(String code, AuthUser user) {
    GameRoom room = requireRoom(code);
    if (room.code().equals(roomByUser.get(user.id()))) {
      // Joining the room you are already in is a no-op, so retries and reloads are safe.
      return locked(room, () -> viewOf(room, user.id()));
    }
    User account = requireAccount(user);
    claimSeat(user.id(), room.code());
    try {
      return locked(room, () -> {
        room.addHuman(account.getId(), account.getUsername(), account.getRating(),
            presence.isOnline(account.getId()));
        publish(room);
        publishLobby();
        return viewOf(room, user.id());
      });
    } catch (RuntimeException e) {
      roomByUser.remove(user.id(), room.code());
      throw e;
    }
  }

  public void leave(String code, AuthUser user) {
    GameRoom room = requireRoom(code);
    locked(room, () -> {
      removeHuman(room, user.id());
      return null;
    });
  }

  public RoomView addBot(String code, AuthUser user) {
    GameRoom room = requireRoom(code);
    return locked(room, () -> {
      requireHost(room, user);
      room.addBot(EloCalculator.BOT_RATING);
      publish(room);
      publishLobby();
      return viewOf(room, user.id());
    });
  }

  public RoomView removeBot(String code, String playerId, AuthUser user) {
    GameRoom room = requireRoom(code);
    return locked(room, () -> {
      requireHost(room, user);
      room.removeBot(playerId);
      publish(room);
      publishLobby();
      return viewOf(room, user.id());
    });
  }

  // --- Match flow ------------------------------------------------------------------------

  /**
   * Starts a match. Order matters here: the room is checked first without being changed,
   * then every human's buy-in leaves their wallet in one transaction, and only then does
   * the match begin - so a refused buy-in leaves the room exactly as it was.
   */
  public RoomView start(String code, AuthUser user) {
    GameRoom room = requireRoom(code);
    return locked(room, () -> {
      requireHost(room, user);
      room.checkCanStart();
      String matchKey = UUID.randomUUID().toString();
      List<Long> humans = room.seats().stream()
          .filter(Seat::isHuman).map(Seat::userId).toList();
      Map<Long, Long> balances;
      try {
        balances = wallet.buyIn(matchKey, humans, room.buyIn());
      } catch (InsufficientChipsException e) {
        String who = room.seatOfUser(e.userId()).map(Seat::name).orElse("A player");
        throw ApiException.conflict(who + " needs " + e.needed()
            + " chips to buy in but has " + e.available());
      }
      pushBalances(balances);
      try {
        room.startMatch(clock.instant(), matchKey);
        room.startHand(random);
        advance(room);
      } catch (RuntimeException e) {
        // The chips have already left the wallets, so hand them straight back.
        returnChips(matchKey, humans.stream()
            .collect(Collectors.toMap(id -> id, id -> (long) room.buyIn())));
        throw e;
      }
      log.info("Match started in room {} with {} players, blinds {}/{}", room.code(),
          room.seats().size(), room.smallBlind(), room.bigBlind());
      publishLobby();
      return viewOf(room, user.id());
    });
  }

  /**
   * A player's move on their turn.
   *
   * @param actionId the turn being answered, as published in the room snapshot
   * @param amount   for a raise, the total street bet to raise to
   */
  public void act(String code, AuthUser user, long actionId, ActionType type, Integer amount) {
    GameRoom room = requireRoom(code);
    locked(room, () -> {
      Seat seat = room.seatOfUser(user.id())
          .orElseThrow(() -> ApiException.forbidden("You are not seated in this room"));
      room.act(seat.playerId(), actionId, type, amount);
      advance(room);
      return null;
    });
  }

  public void chat(String code, AuthUser user, String text) {
    GameRoom room = requireRoom(code);
    String trimmed = text == null ? "" : text.strip();
    if (trimmed.isEmpty() || trimmed.length() > MAX_CHAT_LENGTH) {
      throw ApiException.badRequest("Messages are 1-" + MAX_CHAT_LENGTH + " characters");
    }
    Seat seat = locked(room, () -> room.seatOfUser(user.id())
        .orElseThrow(() -> ApiException.forbidden("You are not seated in this room")));
    events.chat(room.code(),
        new ChatMessage(seat.playerId(), seat.name(), trimmed, clock.instant()));
  }

  /**
   * Moves a room on after any change and tells everyone about it. Caller holds the lock.
   *
   * <p>First, seats whose player is gone act at once, so the table never waits on an empty
   * chair. Then, if the room has reached a new phase, the timer for it is started: a turn
   * clock (plus a bot's "thinking" delay), the next step of an all-in run-out, or the pause
   * on a settled hand. Calling this when nothing has moved on only republishes the room.
   */
  private void advance(GameRoom room) {
    while (room.actor() != null && room.actor().isHuman() && room.actor().isSittingOut()) {
      room.actForAutopilot(random);
    }
    if (room.claimPhaseForTimers()) {
      startPhase(room);
    }
    if (room.takeHandViewsChanged()) {
      for (Seat seat : room.seats()) {
        HandView hand = seat.isHuman() ? room.handOf(seat.userId()) : null;
        if (hand != null) {
          events.handUpdated(seat.userId(), hand);
        }
      }
    }
    publish(room);
  }

  private void startPhase(GameRoom room) {
    Seat actor = room.actor();
    if (actor != null) {
      await(room, properties.turnTimeout(), r -> {
        r.actOnTimeout();
        advance(r);
      });
      if (actor.isBot()) {
        scheduleBot(room);
      }
    } else if (room.isRunningOut()) {
      await(room, properties.runoutDelay(), r -> {
        r.advanceRunout();
        advance(r);
      });
    } else if (room.status() == RoomStatus.SHOWDOWN) {
      handsPlayed.increment();
      Duration pause = room.wasUncontested()
          ? properties.uncontestedDuration()
          : properties.showdownDuration();
      await(room, pause, r -> {
        if (r.hasMoreHands()) {
          r.startHand(random);
          advance(r);
        } else {
          finishMatch(r);
        }
      });
    } else {
      room.cancelPhaseTimer();
      room.setDeadline(null);
    }
  }

  private void finishMatch(GameRoom room) {
    MatchOutcome outcome = room.finishMatch(clock.instant());
    try {
      // One transaction: the match, the new ratings and the chips going back to wallets.
      MatchRecord record = matches.record(outcome);
      room.applyRatingChanges(record.ratingChanges());
      pushBalances(record.balances());
      leaderboard.updateRatings(record.ratingChanges().entrySet().stream()
          .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().after())));
      matchesCompleted.increment();
    } catch (RuntimeException e) {
      // Players still see the final standings. The match record and rating update are lost,
      // but the chips must not be: pay them out on their own.
      log.error("Could not record match for room {}", room.code(), e);
      returnChips(outcome.matchKey(), outcome.payouts());
    }
    for (Seat gone : room.pruneAbsentSeats()) {
      roomByUser.remove(gone.userId(), room.code());
    }
    if (room.hasActiveHumans()) {
      publish(room);
      publishLobby();
    } else {
      closeRoom(room);
    }
  }

  /**
   * Pays chips from a table back into wallets outside the normal end-of-match transaction.
   * If even this fails the buy-ins stay unreturned in the ledger, and the wallet service
   * refunds them when the server next starts.
   */
  private void returnChips(String matchKey, Map<Long, Long> payouts) {
    try {
      pushBalances(wallet.payout(matchKey, payouts));
    } catch (RuntimeException e) {
      log.error("Could not return chips for match {}; they will be refunded on restart",
          matchKey, e);
    }
  }

  private void pushBalances(Map<Long, Long> balances) {
    balances.forEach(events::walletUpdated);
  }

  // --- Timers ----------------------------------------------------------------------------

  /**
   * Starts the clock on the room's current phase: publishes its deadline and schedules what
   * happens if it runs out.
   */
  private void await(GameRoom room, Duration delay, Consumer<GameRoom> onElapsed) {
    long phaseId = room.phaseId();
    room.setDeadline(clock.instant().plus(delay));
    room.setPhaseTimer(scheduler.schedule(
        () -> runIfPhaseUnchanged(room.code(), phaseId, onElapsed),
        clock.instant().plus(delay)));
  }

  /** Lets the bot whose turn it is act after a short, human-looking pause. */
  private void scheduleBot(GameRoom room) {
    long phaseId = room.phaseId();
    long min = properties.botDelayMin().toMillis();
    long max = Math.max(min, properties.botDelayMax().toMillis());
    long delayMs = min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
    scheduler.schedule(
        () -> runIfPhaseUnchanged(room.code(), phaseId, r -> {
          r.actForAutopilot(random);
          advance(r);
        }),
        clock.instant().plusMillis(delayMs));
  }

  private void runIfPhaseUnchanged(String code, long phaseId, Consumer<GameRoom> action) {
    GameRoom room = rooms.get(code);
    if (room == null) {
      return;
    }
    room.lock().lock();
    try {
      if (!room.isClosed() && room.phaseId() == phaseId) {
        action.accept(room);
      }
    } catch (RuntimeException e) {
      log.error("Timer task failed for room {}", code, e);
    } finally {
      room.lock().unlock();
    }
  }

  // --- Presence --------------------------------------------------------------------------

  /** Called when a user's first WebSocket session opens. */
  public void userCameOnline(long userId) {
    setConnected(userId, true);
  }

  /**
   * Called when a user's last WebSocket session closes. They keep their seat for a grace
   * period, so a page reload or a brief network drop does not cost them their place.
   */
  public void userWentOffline(long userId) {
    setConnected(userId, false);
    scheduler.schedule(() -> removeIfStillOffline(userId),
        clock.instant().plus(properties.disconnectGrace()));
  }

  private void setConnected(long userId, boolean connected) {
    GameRoom room = roomOf(userId);
    if (room == null) {
      return;
    }
    locked(room, () -> {
      if (!room.isClosed() && room.seatOfUser(userId).isPresent()) {
        room.setConnected(Seat.playerIdOf(userId), connected);
        publish(room);
      }
      return null;
    });
  }

  private void removeIfStillOffline(long userId) {
    GameRoom room = roomOf(userId);
    if (room == null || presence.isOnline(userId)) {
      return;
    }
    try {
      locked(room, () -> {
        if (room.isClosed() || presence.isOnline(userId)
            || room.seatOfUser(userId).isEmpty()) {
          return null;
        }
        if (room.status() == RoomStatus.WAITING) {
          removeHuman(room, userId);
        } else {
          // Mid-match the seat and its chips are kept, but the table stops waiting for
          // it: the server checks or folds its turns until the player is back.
          room.sitOut(Seat.playerIdOf(userId));
          advance(room);
        }
        return null;
      });
    } catch (RuntimeException e) {
      log.error("Could not remove offline user {} from room {}", userId, room.code(), e);
    }
  }

  /** Closes waiting rooms that nobody has been connected to for a while. */
  @EventListener(ApplicationReadyEvent.class)
  public void startIdleRoomSweep() {
    scheduler.scheduleWithFixedDelay(this::sweepIdleRooms,
        clock.instant().plus(properties.idleRoomTimeout()), properties.idleRoomTimeout());
  }

  void sweepIdleRooms() {
    Instant cutoff = clock.instant().minus(properties.idleRoomTimeout());
    for (GameRoom room : rooms.values()) {
      try {
        locked(room, () -> {
          if (!room.isClosed() && room.status() == RoomStatus.WAITING
              && !room.hasConnectedHumans() && room.lastActivity().isBefore(cutoff)) {
            log.info("Closing idle room {}", room.code());
            closeRoom(room);
          }
          return null;
        });
      } catch (RuntimeException e) {
        log.error("Idle sweep failed for room {}", room.code(), e);
      }
    }
  }

  // --- Internals -------------------------------------------------------------------------

  /** Removes a person from a room. Caller holds the room lock. */
  private void removeHuman(GameRoom room, long userId) {
    Seat seat = room.seatOfUser(userId)
        .orElseThrow(() -> ApiException.notFound("You are not in this room"));
    room.leave(seat.playerId());
    roomByUser.remove(userId, room.code());
    if (!room.hasActiveHumans()) {
      closeRoom(room);
      return;
    }
    // Leaving folded the seat, which may have passed the turn on or ended the hand.
    advance(room);
    publishLobby();
  }

  /** Closes a room for good. Caller holds the room lock. */
  private void closeRoom(GameRoom room) {
    if (room.status() != RoomStatus.WAITING) {
      // Nobody is left to finish the match. The chips settle as they stand - a full refund
      // would let a player who is losing walk out to undo their losses.
      String matchKey = room.matchKey();
      returnChips(matchKey, room.abortMatch());
    }
    room.close();
    rooms.remove(room.code(), room);
    for (Seat seat : room.seats()) {
      if (seat.userId() != null) {
        roomByUser.remove(seat.userId(), room.code());
      }
    }
    publish(room);
    publishLobby();
    log.info("Room {} closed", room.code());
  }

  private void publish(GameRoom room) {
    room.touch(clock.instant());
    events.roomUpdated(room.snapshot(clock.instant()));
  }

  private void publishLobby() {
    events.lobbyUpdated(listRooms());
  }

  private RoomView viewOf(GameRoom room, long userId) {
    HandView hand = room.handOf(userId);
    return new RoomView(room.snapshot(clock.instant()), hand);
  }

  private void claimSeat(long userId, String code) {
    String existing = roomByUser.putIfAbsent(userId, code);
    if (existing != null) {
      throw ApiException.conflict("You are already in room " + existing + ". Leave it first.");
    }
  }

  private void requireHost(GameRoom room, AuthUser user) {
    if (!Seat.playerIdOf(user.id()).equals(room.hostPlayerId())) {
      throw ApiException.forbidden("Only the host can do that");
    }
  }

  private User requireAccount(AuthUser user) {
    return users.findById(user.id())
        .orElseThrow(() -> ApiException.unauthorized("This account no longer exists"));
  }

  private GameRoom requireRoom(String code) {
    GameRoom room = code == null ? null : rooms.get(code.toUpperCase());
    if (room == null) {
      throw ApiException.notFound("Room not found. It may have closed.");
    }
    return room;
  }

  private GameRoom roomOf(long userId) {
    String code = roomByUser.get(userId);
    return code == null ? null : rooms.get(code);
  }

  private String newCode() {
    while (true) {
      StringBuilder code = new StringBuilder(CODE_LENGTH);
      for (int i = 0; i < CODE_LENGTH; i++) {
        code.append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]);
      }
      if (!rooms.containsKey(code.toString())) {
        return code.toString();
      }
    }
  }

  private static <T> T locked(GameRoom room, Supplier<T> action) {
    room.lock().lock();
    try {
      return action.get();
    } finally {
      room.lock().unlock();
    }
  }

  int openRoomCount() {
    return rooms.size();
  }
}
