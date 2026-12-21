package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.Deck;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.RoomSummary;
import com.cardarena.server.game.dto.TurnOptions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A table and the No-Limit Texas Hold'em match being played on it: the server-side source
 * of truth for one game.
 *
 * <p>The room owns the table and the match: who may sit, when a match starts and ends, and
 * how the seats finish. The hand in progress - whose turn it is, what they may bet, who wins
 * which pot - is played by a {@link HoldemHand}, which the room deals and then reports on.
 * Nothing here knows about transport, timers, wallets or storage. The room is
 * <strong>not</strong> thread-safe on its own: callers must hold {@link #lock()} around every
 * call except {@link #summary()}, which reads a snapshot published for lock-free lobby
 * listings.
 *
 * <h2>A match</h2>
 * Every seat starts with {@link #buyIn()} chips and the match lasts {@link #totalHands()}
 * hands at fixed blinds, or until only one seat is left to play. Chips never enter or leave
 * the table during a match, so the stacks plus the pot always add up to
 * {@code seats x buyIn}.
 *
 * <h2>A hand</h2>
 * After every change the room is in exactly one of three states, which is what the caller
 * looks at to decide which timer to run next:
 * <ul>
 *   <li>{@link RoomStatus#PLAYING} with a {@link #turn()}: one seat owes a decision;</li>
 *   <li>{@link RoomStatus#PLAYING} and {@link #isRunningOut()}: nobody can bet any more, the
 *       hands are face up and {@link #advanceRunout()} deals the rest of the board;</li>
 *   <li>{@link RoomStatus#SHOWDOWN}: the hand is settled.</li>
 * </ul>
 */
public final class GameRoom {

  /** Cards dealt face down to each seat. */
  public static final int HOLE_CARDS = 2;
  /** The buy-in, and so every starting stack, is this many big blinds. */
  public static final int BUY_IN_BIG_BLINDS = 50;


  private static final List<String> BOT_NAMES =
      List.of("Ada", "Linus", "Grace", "Alan", "Edsger", "Barbara", "Dennis", "Margaret");

  private final String code;
  private final String name;
  private final int maxPlayers;
  private final int totalHands;
  private final int bigBlind;
  private final Instant createdAt;
  private final ReentrantLock lock = new ReentrantLock();

  private final List<Seat> seats = new ArrayList<>();
  private final List<HandResult> handLog = new ArrayList<>();
  /** Numbers the turns; never reset, so an answer to an old turn can always be told apart. */
  private final Sequence actionIds = new Sequence();
  /** Moves on whenever the room starts waiting for something new. See {@link #phaseId()}. */
  private final Sequence phases = new Sequence();
  private String hostPlayerId;
  private boolean closed;
  private long version;
  private long timedPhaseId = -1;
  private int botSequence;
  private String matchKey;
  private Instant deadline;
  private Instant matchStartedAt;
  private Instant lastActivity;
  private List<Standing> finalStandings;
  private ScheduledFuture<?> phaseTimer;

  // The match in progress
  private int handNumber;
  private int buttonIndex = -1;
  /** The hand being played or just settled; {@code null} between matches. */
  private HoldemHand hand;
  private boolean handViewsChanged;

  private volatile RoomSummary summary;

  public GameRoom(String code, String name, int maxPlayers, int totalHands, int bigBlind,
      Instant now) {
    if (bigBlind < 2 || bigBlind % 2 != 0) {
      throw new GameRuleException("The big blind must be an even number of chips");
    }
    this.code = code;
    this.name = name;
    this.maxPlayers = maxPlayers;
    this.totalHands = totalHands;
    this.bigBlind = bigBlind;
    this.createdAt = now;
    this.lastActivity = now;
    refreshSummary();
  }

  // --- Seating ---------------------------------------------------------------------------

  public Seat addHuman(long userId, String displayName, int rating, boolean connected) {
    requireOpenForSeating();
    if (seatOfUser(userId).isPresent()) {
      throw new GameRuleException("You are already seated in this room");
    }
    Seat seat = Seat.human(userId, displayName, rating, connected);
    seats.add(seat);
    if (hostPlayerId == null) {
      hostPlayerId = seat.playerId();
    }
    return seat;
  }

  public Seat addBot(int rating) {
    requireOpenForSeating();
    Seat seat = Seat.bot("b" + (++botSequence), nextBotName(), rating);
    seats.add(seat);
    return seat;
  }

  public void removeBot(String playerId) {
    if (status() != RoomStatus.WAITING) {
      throw new GameRuleException("Bots cannot be removed during a match");
    }
    Seat seat = requireSeat(playerId);
    if (!seat.isBot()) {
      throw new GameRuleException("Only bots can be removed");
    }
    seats.remove(seat);
  }

  /**
   * Takes a player out of the room. Between matches the seat is freed. During a match the
   * seat and its chips stay: it is folded out of the current hand at once (unless it is
   * all-in, when its chips ride), forfeiting everything it has bet, and from then on the
   * server checks or folds for it.
   *
   * @return {@code true} if the seat was freed, {@code false} if it now sits out
   */
  public boolean leave(String playerId) {
    Seat seat = requireSeat(playerId);
    boolean freed = hand == null;
    if (freed) {
      seats.remove(seat);
    } else {
      seat.markLeft();
      hand.foldAbsent(seat);
      collectFromHand();
    }
    reassignHostIfNeeded();
    return freed;
  }

  private void requireOpenForSeating() {
    if (closed) {
      throw new GameRuleException("This room is closed");
    }
    if (status() != RoomStatus.WAITING) {
      throw new GameRuleException("A match is in progress in this room");
    }
    if (seats.size() >= maxPlayers) {
      throw new GameRuleException("This room is full");
    }
  }

  private String nextBotName() {
    for (String candidate : BOT_NAMES) {
      String botName = candidate + " (bot)";
      if (seats.stream().noneMatch(s -> s.name().equals(botName))) {
        return botName;
      }
    }
    return "Bot " + botSequence;
  }

  private void reassignHostIfNeeded() {
    boolean hostPresent = seats.stream()
        .anyMatch(s -> s.playerId().equals(hostPlayerId) && s.isHuman() && !s.hasLeft());
    if (!hostPresent) {
      hostPlayerId = seats.stream()
          .filter(s -> s.isHuman() && !s.hasLeft())
          .map(Seat::playerId)
          .findFirst()
          .orElse(null);
    }
  }

  // --- Match flow ------------------------------------------------------------------------

  /**
   * Verifies a match could start right now, without changing anything. Chips are taken from
   * wallets between this check and {@link #startMatch}, so it must not have side effects.
   */
  public void checkCanStart() {
    if (closed) {
      throw new GameRuleException("This room is closed");
    }
    if (status() != RoomStatus.WAITING) {
      throw new GameRuleException("A match is already in progress");
    }
    if (seats.size() < 2) {
      throw new GameRuleException("At least two players are needed to start");
    }
  }

  /**
   * Gives every seat its starting stack. The first hand is dealt by {@link #startHand}.
   *
   * @param matchKey the key the players' buy-ins were recorded under in the chip ledger
   */
  public void startMatch(Instant now, String matchKey) {
    checkCanStart();
    seats.forEach(seat -> seat.resetForMatch(buyIn()));
    handLog.clear();
    finalStandings = null;
    handNumber = 0;
    buttonIndex = -1;
    matchStartedAt = now;
    this.matchKey = matchKey;
  }

  /** Whether another hand should be dealt once the current one is settled. */
  public boolean hasMoreHands() {
    if (matchKey == null || handNumber >= totalHands) {
      return false;
    }
    // A match needs two seats with chips, and at least two parties who have not walked
    // away: nobody is made to sit through a match against empty chairs.
    long funded = seats.stream().filter(s -> s.stack() > 0).count();
    long present = seats.stream().filter(s -> s.stack() > 0 && !s.hasLeft()).count();
    return funded >= 2 && present >= 2;
  }

  /** Shuffles a fresh deck and starts the next hand. */
  public void startHand(Random random) {
    Deck fresh = new Deck();
    fresh.shuffle(random);
    startHand(fresh);
  }

  /**
   * Starts the next hand from the given deck: moves the button, posts the blinds, deals two
   * cards to every seat with chips (starting left of the button) and opens the betting.
   */
  void startHand(Deck handDeck) {
    if (status() == RoomStatus.PLAYING || !hasMoreHands()) {
      throw new IllegalStateException(
          "Cannot deal in " + status() + " after hand " + handNumber);
    }
    handNumber++;
    hand = HoldemHand.deal(Collections.unmodifiableList(seats), handDeck, buttonIndex,
        handNumber, bigBlind, actionIds, phases);
    buttonIndex = hand.buttonIndex();
    collectFromHand();
  }

  /**
   * A player's decision on their turn. The server trusts nothing the client sends: it must
   * be this seat's turn, the action must answer the turn currently open, and the move must
   * be legal for the chips on the table.
   *
   * @param amount for a raise (or opening bet), the total street bet to raise to
   */
  public void act(String playerId, long answeredActionId, ActionType type, Integer amount) {
    Seat seat = requireSeat(playerId);
    if (actor() == null) {
      throw new GameRuleException("There is nothing to act on right now");
    }
    hand.act(seat, answeredActionId, type, amount == null ? 0 : amount);
    collectFromHand();
  }

  /**
   * Makes the decision for the seat whose turn it is when nobody is sitting there: a bot
   * plays its strategy, an absent player checks if that is free and otherwise folds. Does
   * nothing if the seat to act is a present human.
   */
  public void actForAutopilot(Random random) {
    if (hand != null) {
      hand.actForAutopilot(random);
      collectFromHand();
    }
  }

  /**
   * Acts for the seat whose clock ran out: checks if that is free, otherwise folds. A
   * timeout never puts chips in - those are only ever bet on the player's own say-so.
   */
  public void actOnTimeout() {
    if (hand != null) {
      hand.actOnTimeout();
      collectFromHand();
    }
  }

  /**
   * One step of an all-in run-out: deals the next street, or settles the hand once the
   * river is out.
   */
  public void advanceRunout() {
    if (!isRunningOut()) {
      throw new IllegalStateException("No run-out in progress");
    }
    hand.advanceRunout();
    collectFromHand();
  }

  /**
   * Picks up what the hand just did: new cards mean the private hand views must be sent
   * again, and a hand that has been settled goes on the match log, once.
   */
  private void collectFromHand() {
    handViewsChanged |= hand.takeViewsChanged();
    if (hand.isSettled() && handLog.size() < handNumber) {
      handLog.add(hand.result());
    }
  }

  /** What a bot would be told about the turn currently open to {@code seat}. */
  BotStrategy.Spot botSpot(Seat seat) {
    return hand.botSpot(seat);
  }


  /** Ends the match, ranks the seats by their stacks and returns the room to waiting. */
  public MatchOutcome finishMatch(Instant now) {
    if (status() != RoomStatus.SHOWDOWN || hasMoreHands()) {
      throw new IllegalStateException(
          "Match cannot finish in " + status() + " at hand " + handNumber);
    }
    finalStandings = Standing.rank(seats, buyIn());
    MatchOutcome outcome = new MatchOutcome(matchKey, code, name, handNumber, bigBlind, buyIn(),
        matchStartedAt, now, finalStandings, List.copyOf(handLog));
    backToWaiting();
    return outcome;
  }


  /**
   * Stops a match that nobody is left to finish. Nothing is ranked or stored. A hand still
   * in progress is settled on the spot - the rest of the board is dealt and the pots
   * awarded - so chips already bet are never refunded: a refund would let a player who is
   * losing walk out to undo their losses.
   *
   * @return what every human takes back from the table: their stack. Empty when no match
   *         was running.
   */
  public Map<Long, Long> abortMatch() {
    Map<Long, Long> payouts = new LinkedHashMap<>();
    if (hand == null) {
      return payouts;
    }
    if (!hand.isSettled()) {
      hand.settleNow();
      collectFromHand();
    }
    for (Seat seat : seats) {
      if (seat.isHuman()) {
        payouts.put(seat.userId(), (long) seat.stack());
      }
    }
    finalStandings = null;
    backToWaiting();
    return payouts;
  }

  private void backToWaiting() {
    seats.forEach(Seat::leaveTable);
    hand = null;
    deadline = null;
    matchKey = null;
    handNumber = 0;
    buttonIndex = -1;
    phases.next();
  }

  /** Records the rating changes of the match that just finished. */
  public void applyRatingChanges(Map<Long, RatingChange> changes) {
    if (finalStandings == null) {
      return;
    }
    finalStandings = finalStandings.stream()
        .map(s -> {
          RatingChange change = s.userId() == null ? null : changes.get(s.userId());
          return change == null ? s : s.withRating(change.before(), change.after());
        })
        .toList();
    for (Seat seat : seats) {
      RatingChange change = seat.userId() == null ? null : changes.get(seat.userId());
      if (change != null) {
        seat.setRating(change.after());
      }
    }
  }

  /**
   * Frees the seats of humans who left or dropped during the match.
   *
   * @return the seats that were removed
   */
  public List<Seat> pruneAbsentSeats() {
    List<Seat> removed = seats.stream()
        .filter(s -> s.isHuman() && (s.hasLeft() || !s.isConnected()))
        .toList();
    seats.removeAll(removed);
    reassignHostIfNeeded();
    return removed;
  }

  // --- Presence --------------------------------------------------------------------------

  /** A reconnecting player also takes their seat back from the autopilot. */
  public void setConnected(String playerId, boolean connected) {
    seat(playerId).filter(s -> !s.hasLeft()).ifPresent(s -> s.setConnected(connected));
  }

  /**
   * Hands a seat to the autopilot because its player has been disconnected too long. The
   * seat checks or folds until they reconnect; the caller should let it act right away if
   * the table is waiting on it.
   */
  public void sitOut(String playerId) {
    seat(playerId)
        .filter(s -> s.isHuman() && hand != null)
        .ifPresent(s -> s.setAway(true));
  }

  /** Whether at least one person (not a bot, not walked away) still holds a seat. */
  public boolean hasActiveHumans() {
    return seats.stream().anyMatch(s -> s.isHuman() && !s.hasLeft());
  }

  public boolean hasConnectedHumans() {
    return seats.stream().anyMatch(s -> s.isHuman() && !s.hasLeft() && s.isConnected());
  }

  public void close() {
    closed = true;
    cancelPhaseTimer();
    phases.next();
  }

  // --- Views -----------------------------------------------------------------------------

  /** Marks a change: bumps the version clients use to order snapshots. */
  public void touch(Instant now) {
    version++;
    lastActivity = now;
    refreshSummary();
  }

  public RoomSnapshot snapshot(Instant now) {
    RoomStatus status = status();
    List<PlayerView> players = seats.stream()
        .map(s -> new PlayerView(s.playerId(), s.userId(), s.name(), s.isBot(),
            s.isConnected() && !s.hasLeft(), s.rating(), s.stack(), s.bet(), s.isInHand(),
            s.hasFolded(), s.isAllIn(), s.isHuman() && s.isSittingOut(), s.lastAction(),
            cardsPublic(s) ? s.holeCards() : null))
        .toList();
    HandResult showdown = status == RoomStatus.SHOWDOWN ? hand.result() : null;
    return new RoomSnapshot(code, name, hostPlayerId, maxPlayers, totalHands, smallBlind(),
        bigBlind, buyIn(), status, closed, version, handNumber, street(), board(),
        showdown != null ? showdown.pot() : pot(), currentBet(),
        hand == null ? null : hand.buttonId(), hand == null ? null : hand.smallBlindId(),
        hand == null ? null : hand.bigBlindId(), turn(),
        deadline == null ? null : deadline.toEpochMilli(), now.toEpochMilli(), players,
        showdown, finalStandings);
  }

  /**
   * Hole cards are public only once betting is over for good: while an all-in board is run
   * out, and at showdown for the seats that had to show.
   */
  private boolean cardsPublic(Seat seat) {
    return switch (status()) {
      case PLAYING -> hand.isRunningOut() && seat.isLive();
      case SHOWDOWN -> seat.hasShown();
      case WAITING -> false;
    };
  }

  /** The decision being waited for, or {@code null} when nobody is to act. */
  public TurnOptions turn() {
    return hand == null ? null : hand.turn();
  }

  /** The seat whose turn it is, or {@code null}. */
  public Seat actor() {
    return hand == null ? null : hand.actor();
  }

  /** The user's private cards for the current hand, or {@code null} if they hold none. */
  public HandView handOf(long userId) {
    return seatOfUser(userId)
        .filter(s -> hand != null && s.isInHand())
        .map(s -> hand.viewFor(code, s))
        .orElse(null);
  }

  /**
   * Whether private hands changed (a deal, or new board cards) since this was last asked.
   * Asking resets it.
   */
  public boolean takeHandViewsChanged() {
    boolean changed = handViewsChanged;
    handViewsChanged = false;
    return changed;
  }

  /** Lobby row for this room. Safe to read without the lock. */
  public RoomSummary summary() {
    return summary;
  }

  private void refreshSummary() {
    String hostName = seats.stream()
        .filter(s -> s.playerId().equals(hostPlayerId))
        .map(Seat::name)
        .findFirst()
        .orElse("");
    summary = new RoomSummary(
        code, name, hostName, seats.size(), maxPlayers, totalHands, bigBlind, status());
  }

  // --- Accessors -------------------------------------------------------------------------

  public Optional<Seat> seat(String playerId) {
    return seats.stream().filter(s -> s.playerId().equals(playerId)).findFirst();
  }

  public Optional<Seat> seatOfUser(long userId) {
    return seat(Seat.playerIdOf(userId));
  }

  private Seat requireSeat(String playerId) {
    return seat(playerId)
        .orElseThrow(() -> new GameRuleException("That player is not in this room"));
  }

  public List<Seat> seats() {
    return List.copyOf(seats);
  }

  public ReentrantLock lock() {
    return lock;
  }

  public String code() {
    return code;
  }

  public String name() {
    return name;
  }

  public int maxPlayers() {
    return maxPlayers;
  }

  public int totalHands() {
    return totalHands;
  }

  public int bigBlind() {
    return bigBlind;
  }

  public int smallBlind() {
    return bigBlind / 2;
  }

  /** Chips each player puts on the table for a match, and so every seat's starting stack. */
  public int buyIn() {
    return bigBlind * BUY_IN_BIG_BLINDS;
  }

  /** Every chip in the middle: all bets of the hand so far, the current street included. */
  public int pot() {
    return status() == RoomStatus.PLAYING ? hand.pot() : 0;
  }

  /** Ledger key of the running match, or {@code null} between matches. */
  public String matchKey() {
    return matchKey;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant lastActivity() {
    return lastActivity;
  }

  public String hostPlayerId() {
    return hostPlayerId;
  }

  /** Waiting between matches; otherwise playing a hand or showing how it ended. */
  public RoomStatus status() {
    if (hand == null) {
      return RoomStatus.WAITING;
    }
    return hand.isSettled() ? RoomStatus.SHOWDOWN : RoomStatus.PLAYING;
  }

  public boolean isClosed() {
    return closed;
  }

  public int handNumber() {
    return handNumber;
  }

  public Street street() {
    return hand == null ? null : hand.street();
  }

  public List<Card> board() {
    return hand == null ? List.of() : hand.board();
  }

  public int currentBet() {
    return hand == null ? 0 : hand.currentBet();
  }

  /** True while an all-in board is being dealt out with the hands face up. */
  public boolean isRunningOut() {
    return hand != null && hand.isRunningOut();
  }

  /** Whether the hand just settled ended without a showdown. */
  public boolean wasUncontested() {
    return hand != null && hand.wasUncontested();
  }

  public List<HandResult> handLog() {
    return List.copyOf(handLog);
  }

  public long version() {
    return version;
  }

  /**
   * Changes whenever the room starts waiting for something new: a different turn, the next
   * run-out card, the end of a showdown. Timers capture it when scheduled and do nothing if
   * it has moved on by the time they fire.
   */
  public long phaseId() {
    return phases.value();
  }

  /**
   * Whether timers still have to be set up for the current phase. Returns true once per
   * phase, so re-examining a room that has not moved on never restarts its clock.
   */
  public boolean claimPhaseForTimers() {
    if (timedPhaseId == phases.value()) {
      return false;
    }
    timedPhaseId = phases.value();
    return true;
  }

  public Instant deadline() {
    return deadline;
  }

  public void setDeadline(Instant deadline) {
    this.deadline = deadline;
  }

  public List<Standing> finalStandings() {
    return finalStandings;
  }

  public void setPhaseTimer(ScheduledFuture<?> timer) {
    cancelPhaseTimer();
    this.phaseTimer = timer;
  }

  public void cancelPhaseTimer() {
    if (phaseTimer != null) {
      phaseTimer.cancel(false);
      phaseTimer = null;
    }
  }
}