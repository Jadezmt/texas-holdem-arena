package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.Deck;
import com.cardarena.engine.hand.Hand;
import com.cardarena.engine.hand.HandEvaluator;
import com.cardarena.engine.hand.HandRank;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.RoomSnapshot;
import com.cardarena.server.game.dto.RoomSnapshot.PlayerView;
import com.cardarena.server.game.dto.RoomSummary;
import com.cardarena.server.game.dto.TurnOptions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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
 * <p>This class holds the rules - who may sit, whose turn it is, what they may bet, who wins
 * which pot - and nothing about transport, timers, wallets or storage. It is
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
  /** An all-in bet or raise of at least this many big blinds counts as a shove. */
  static final int SHOVE_BIG_BLINDS = 10;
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
  private String hostPlayerId;
  private RoomStatus status = RoomStatus.WAITING;
  private boolean closed;
  private long version;
  private long phaseId;
  private long timedPhaseId = -1;
  private int botSequence;
  private String matchKey;
  private Instant deadline;
  private Instant matchStartedAt;
  private Instant lastActivity;
  private List<Standing> finalStandings;
  private ScheduledFuture<?> phaseTimer;

  // The hand in progress
  private int handNumber;
  private Deck deck;
  private final List<Card> board = new ArrayList<>();
  private Street street;
  private int buttonIndex = -1;
  private int smallBlindIndex = -1;
  private int bigBlindIndex = -1;
  private int actorIndex = -1;
  private long actionId;
  /** The highest bet on this street: what every seat must match to stay in. */
  private int currentBet;
  /** Size of the last full bet or raise; the next raise must be at least this much more. */
  private int raiseSize;
  /** The bet level at which betting was last (re)opened to everyone. */
  private int reopenLevel;
  private boolean runningOut;
  private boolean uncontested;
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
    if (status != RoomStatus.WAITING) {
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
    boolean freed = status == RoomStatus.WAITING;
    if (freed) {
      seats.remove(seat);
    } else {
      seat.markLeft();
      foldAbsent(seat);
    }
    reassignHostIfNeeded();
    return freed;
  }

  private void requireOpenForSeating() {
    if (closed) {
      throw new GameRuleException("This room is closed");
    }
    if (status != RoomStatus.WAITING) {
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
    if (status != RoomStatus.WAITING) {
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
    if (status == RoomStatus.PLAYING || !hasMoreHands()) {
      throw new IllegalStateException("Cannot deal in " + status + " after hand " + handNumber);
    }
    handNumber++;
    deck = handDeck;
    board.clear();
    runningOut = false;
    uncontested = false;
    for (Seat seat : seats) {
      seat.clearHand();
    }
    buttonIndex = nextFunded(buttonIndex);
    List<Integer> order = fundedAfter(buttonIndex);
    if (order.size() == 2) {
      // Heads-up the button posts the small blind and acts first before the flop.
      smallBlindIndex = buttonIndex;
      bigBlindIndex = order.get(0);
    } else {
      smallBlindIndex = order.get(0);
      bigBlindIndex = order.get(1);
    }
    for (int index : order) {
      seats.get(index).deal(deck.deal(HOLE_CARDS));
    }
    postBlind(seats.get(smallBlindIndex), smallBlind(), ActionType.SMALL_BLIND);
    postBlind(seats.get(bigBlindIndex), bigBlind, ActionType.BIG_BLIND);

    street = Street.PREFLOP;
    // The price to stay in is the full big blind even if the blind itself came up short.
    currentBet = bigBlind;
    raiseSize = bigBlind;
    reopenLevel = bigBlind;
    status = RoomStatus.PLAYING;
    handViewsChanged = true;
    phaseId++;
    continueBetting(next(bigBlindIndex));
  }

  private void postBlind(Seat seat, int blind, ActionType type) {
    seat.commit(Math.min(blind, seat.stack()));
    seat.record(seat.isAllIn() ? ActionType.ALL_IN : type);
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
    if (status != RoomStatus.PLAYING || actorIndex < 0) {
      throw new GameRuleException("There is nothing to act on right now");
    }
    if (seats.get(actorIndex) != seat) {
      throw new GameRuleException("It is not your turn");
    }
    if (answeredActionId != actionId) {
      throw new GameRuleException("That action is out of date");
    }
    apply(seat, type, amount == null ? 0 : amount);
  }

  /**
   * Makes the decision for the seat whose turn it is when nobody is sitting there: a bot
   * plays its strategy, an absent player checks if that is free and otherwise folds. Does
   * nothing if the seat to act is a present human.
   */
  public void actForAutopilot(Random random) {
    Seat seat = actor();
    if (seat == null || !seat.isAutopilot()) {
      return;
    }
    if (!seat.isBot()) {
      checkOrFold(seat);
      return;
    }
    BotStrategy.Decision decision = BotStrategy.decide(botSpot(seat), random);
    try {
      apply(seat, decision.type(), decision.amount());
    } catch (GameRuleException e) {
      // A bot must never stall the table; if its plan was not legal, take the safe option.
      checkOrFold(seat);
    }
  }

  /**
   * Acts for the seat whose clock ran out: checks if that is free, otherwise folds. A
   * timeout never puts chips in - those are only ever bet on the player's own say-so.
   */
  public void actOnTimeout() {
    Seat seat = actor();
    if (seat != null) {
      checkOrFold(seat);
    }
  }

  private void checkOrFold(Seat seat) {
    apply(seat, currentBet > seat.bet() ? ActionType.FOLD : ActionType.CHECK, 0);
  }

  /** What a bot would be told about the turn currently open to {@code seat}. */
  BotStrategy.Spot botSpot(Seat seat) {
    TurnOptions options = turn();
    int opponents = (int) seats.stream().filter(s -> s != seat && s.isLive()).count();
    // The seats that have already put in the price the bot is being asked to pay.
    List<Seat> atThePrice = seats.stream()
        .filter(s -> s != seat && s.isInHand() && !s.hasFolded()
            && currentBet > 0 && (s.isAllIn() || s.bet() >= currentBet))
        .toList();
    int pressure = atThePrice.stream().mapToInt(Seat::shoves).max().orElse(0);
    return new BotStrategy.Spot(seat.holeCards(), List.copyOf(board), opponents, pot(),
        options.toCall(), seat.bet(), seat.stack(), currentBet, options.canRaise(),
        options.minRaiseTo(), options.maxRaiseTo(), bigBlind, Math.max(1, atThePrice.size()),
        pressure);
  }

  private void apply(Seat seat, ActionType type, int amount) {
    TurnOptions options = turn();
    switch (type) {
      case FOLD -> seat.fold();
      case CHECK -> check(seat, options);
      case CALL -> {
        if (options.toCall() == 0) {
          check(seat, options);
        } else {
          seat.commit(options.toCall());
          seat.record(seat.isAllIn() ? ActionType.ALL_IN : ActionType.CALL);
        }
      }
      case RAISE -> raise(seat, options, amount);
      default -> throw new GameRuleException("You can fold, check, call or raise");
    }
    seat.setActed(true);
    phaseId++;
    if (liveSeats() == 1) {
      settleUncontested();
    } else {
      continueBetting(next(seats.indexOf(seat)));
    }
  }

  private void check(Seat seat, TurnOptions options) {
    if (options.toCall() > 0) {
      throw new GameRuleException(
          "You cannot check: there are " + options.toCall() + " chips to call");
    }
    seat.record(ActionType.CHECK);
  }

  private void raise(Seat seat, TurnOptions options, int raiseTo) {
    if (!options.canRaise()) {
      throw new GameRuleException("You cannot raise here");
    }
    if (raiseTo < options.minRaiseTo() || raiseTo > options.maxRaiseTo()) {
      throw new GameRuleException("A raise here must be to between " + options.minRaiseTo()
          + " and " + options.maxRaiseTo() + " chips");
    }
    boolean opening = currentBet == 0;
    int increase = raiseTo - currentBet;
    seat.commit(raiseTo - seat.bet());
    if (increase >= raiseSize) {
      // A full raise: it sets the size of the next one and lets everyone act again.
      raiseSize = increase;
      reopenBetting(raiseTo, seat);
    } else if (raiseTo - reopenLevel >= raiseSize) {
      // Short all-ins that together amount to a full raise reopen the betting too.
      reopenBetting(raiseTo, seat);
    }
    // Otherwise this is an all-in for less than a full raise: it must be called, but seats
    // that have already acted may not raise again because of it.
    currentBet = raiseTo;
    if (seat.isAllIn() && raiseTo >= SHOVE_BIG_BLINDS * bigBlind) {
      seat.markShove();
    }
    seat.record(seat.isAllIn() ? ActionType.ALL_IN
        : opening ? ActionType.BET : ActionType.RAISE);
  }

  private void reopenBetting(int level, Seat raiser) {
    reopenLevel = level;
    for (Seat other : seats) {
      if (other != raiser) {
        other.setActed(false);
      }
    }
  }

  /**
   * Hands the turn to the next seat that owes a decision, scanning from {@code from}; if
   * nobody does, the betting round is over.
   */
  private void continueBetting(int from) {
    int index = from;
    for (int i = 0; i < seats.size(); i++) {
      if (owesDecision(seats.get(index))) {
        actorIndex = index;
        actionId++;
        return;
      }
      index = next(index);
    }
    closeStreet();
  }

  /**
   * A seat owes a decision when it faces a bet it has not matched, or when it has not yet
   * had its say and there is somebody left to bet against.
   */
  private boolean owesDecision(Seat seat) {
    if (!seat.canAct()) {
      return false;
    }
    return seat.bet() < currentBet || (!seat.hasActed() && seatsAbleToAct() > 1);
  }

  private void closeStreet() {
    actorIndex = -1;
    returnUncalledBet();
    if (street == Street.RIVER) {
      settleShowdown();
    } else if (seatsAbleToAct() <= 1) {
      // Nobody is left to bet against: turn the hands up and deal the rest of the board.
      runningOut = true;
      phaseId++;
    } else {
      dealNextStreet();
      continueBetting(next(buttonIndex));
    }
  }

  private void dealNextStreet() {
    street = street.next();
    board.addAll(deck.deal(street.boardCards() - board.size()));
    seats.forEach(Seat::newStreet);
    currentBet = 0;
    raiseSize = bigBlind;
    reopenLevel = 0;
    handViewsChanged = true;
    phaseId++;
  }

  /**
   * One step of an all-in run-out: deals the next street, or settles the hand once the
   * river is out.
   */
  public void advanceRunout() {
    if (status != RoomStatus.PLAYING || !runningOut) {
      throw new IllegalStateException("No run-out in progress");
    }
    if (street == Street.RIVER) {
      settleShowdown();
    } else {
      dealNextStreet();
    }
  }

  /** Folds a seat whose player is gone, whether or not it is that seat's turn. */
  private void foldAbsent(Seat seat) {
    if (status != RoomStatus.PLAYING || !seat.canAct()) {
      return;
    }
    if (actor() == seat) {
      apply(seat, ActionType.FOLD, 0);
      return;
    }
    seat.fold();
    if (liveSeats() == 1) {
      phaseId++;
      settleUncontested();
      return;
    }
    // A bet whose owner has gone no longer has to be called: the chips stay in the pot as
    // dead money, and the price to stay in drops back to the highest bet still standing.
    int standing = seats.stream().filter(Seat::isLive).mapToInt(Seat::bet).max().orElse(0);
    if (street == Street.PREFLOP) {
      standing = Math.max(standing, bigBlind);
    }
    boolean cheaper = standing < currentBet;
    if (cheaper) {
      currentBet = standing;
      raiseSize = bigBlind;
      reopenLevel = Math.min(reopenLevel, standing);
    }
    if (actorIndex >= 0 && (cheaper || !owesDecision(seats.get(actorIndex)))) {
      // The turn on offer has changed, or was only waiting on the seat that just left.
      phaseId++;
      continueBetting(actorIndex);
    }
  }

  /**
   * Gives back the part of the biggest bet that no other seat matched. Only a seat still in
   * the hand gets chips back: a player who bets and then walks out leaves the whole bet
   * behind, so leaving can never be used to take back a bluff.
   */
  private void returnUncalledBet() {
    Seat top = null;
    int second = 0;
    for (Seat seat : seats) {
      if (!seat.isInHand()) {
        continue;
      }
      if (top == null || seat.committed() > top.committed()) {
        second = top == null ? 0 : top.committed();
        top = seat;
      } else {
        second = Math.max(second, seat.committed());
      }
    }
    if (top != null && top.isLive() && top.committed() > second) {
      top.refund(top.committed() - second);
    }
  }

  // --- Settling a hand -------------------------------------------------------------------

  /** Everyone else folded: the last seat takes the pot and keeps its cards to itself. */
  private void settleUncontested() {
    actorIndex = -1;
    returnUncalledBet();
    Seat winner = seats.stream().filter(Seat::isLive).findFirst().orElseThrow();
    int pot = pot();
    Map<Seat, Integer> won = Map.of(winner, pot);
    uncontested = true;
    finishHand(pot, List.of(new HandResult.Pot(pot, List.of(winner.playerId()))), won, Map.of());
  }

  /**
   * Turns up every hand still in and awards the pots. Each pot goes to the best hand among
   * the seats eligible for it; equal hands split it, and chips that do not divide evenly go
   * one at a time to the winners nearest the button's left.
   */
  private void settleShowdown() {
    actorIndex = -1;
    Map<Seat, Hand> hands = new LinkedHashMap<>();
    List<PotBuilder.Stake> stakes = new ArrayList<>();
    for (int i = 0; i < seats.size(); i++) {
      Seat seat = seats.get(i);
      if (!seat.isInHand()) {
        continue;
      }
      stakes.add(new PotBuilder.Stake(i, seat.committed(), seat.hasFolded()));
      if (seat.isLive()) {
        List<Card> cards = new ArrayList<>(seat.holeCards());
        cards.addAll(board);
        hands.put(seat, HandEvaluator.evaluate(cards));
        seat.show();
      }
    }
    int pot = pot();
    Map<Seat, Integer> won = new LinkedHashMap<>();
    List<HandResult.Pot> pots = new ArrayList<>();
    for (PotBuilder.Pot share : PotBuilder.build(stakes)) {
      List<Seat> eligible = share.eligible().stream().map(seats::get).toList();
      Hand best = eligible.stream().map(hands::get).max(Comparator.naturalOrder()).orElseThrow();
      List<Seat> winners = eligible.stream()
          .filter(s -> hands.get(s).compareTo(best) == 0)
          .sorted(Comparator.comparingInt(this::distanceFromButton))
          .toList();
      int each = share.amount() / winners.size();
      int odd = share.amount() % winners.size();
      for (int i = 0; i < winners.size(); i++) {
        won.merge(winners.get(i), each + (i < odd ? 1 : 0), Integer::sum);
      }
      pots.add(new HandResult.Pot(share.amount(),
          winners.stream().map(Seat::playerId).toList()));
    }
    uncontested = false;
    finishHand(pot, pots, won, hands);
  }

  private void finishHand(int pot, List<HandResult.Pot> pots, Map<Seat, Integer> won,
      Map<Seat, Hand> hands) {
    // Winners first, then the other hands shown from strongest to weakest, then the folds.
    // The sort is stable, so seat order is kept wherever two seats rank the same.
    List<Seat> order = new ArrayList<>(seats.stream().filter(Seat::isInHand).toList());
    order.sort(Comparator
        .comparing((Seat s) -> !won.containsKey(s))
        .thenComparing(Seat::hasFolded)
        .thenComparing(hands::get, Comparator.nullsLast(Comparator.reverseOrder())));

    List<HandResult.Entry> entries = new ArrayList<>();
    for (Seat seat : order) {
      Hand hand = hands.get(seat);
      int collected = won.getOrDefault(seat, 0);
      entries.add(new HandResult.Entry(seat.playerId(), seat.name(), seat.isBot(),
          seat.hasFolded(), hand != null, hand == null ? null : seat.holeCards(),
          hand == null ? null : hand.rank(), hand == null ? null : hand.cards(),
          collected > 0, collected, collected - seat.committed()));
      seat.win(collected);
      seat.sweepBet();
      if (seat.stack() == 0) {
        seat.markBusted(handNumber);
      }
    }
    handLog.add(new HandResult(handNumber, List.copyOf(board), pot, List.copyOf(pots),
        List.copyOf(entries)));
    status = RoomStatus.SHOWDOWN;
    runningOut = false;
    currentBet = 0;
    phaseId++;
  }

  /** Ends the match, ranks the seats by their stacks and returns the room to waiting. */
  public MatchOutcome finishMatch(Instant now) {
    if (status != RoomStatus.SHOWDOWN || hasMoreHands()) {
      throw new IllegalStateException(
          "Match cannot finish in " + status + " at hand " + handNumber);
    }
    List<Standing> standings = new ArrayList<>();
    for (Seat seat : seats) {
      int ahead = (int) seats.stream().filter(other -> outlasted(other, seat)).count();
      standings.add(new Standing(seat.playerId(), seat.userId(), seat.name(), seat.isBot(),
          seat.stack() - buyIn(), ahead + 1, null, null));
    }
    standings.sort(Comparator.comparingInt(Standing::placement));
    finalStandings = List.copyOf(standings);
    MatchOutcome outcome = new MatchOutcome(matchKey, code, name, handNumber, bigBlind, buyIn(),
        matchStartedAt, now, finalStandings, List.copyOf(handLog));
    backToWaiting();
    return outcome;
  }

  /** Whether {@code a} finished strictly ahead of {@code b}. */
  private static boolean outlasted(Seat a, Seat b) {
    if (a.stack() != b.stack()) {
      return a.stack() > b.stack();
    }
    // Both lost everything: whoever went out in a later hand did better.
    return a.stack() == 0 && a.bustedAtHand() > b.bustedAtHand();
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
    if (status == RoomStatus.WAITING) {
      return payouts;
    }
    if (status == RoomStatus.PLAYING) {
      actorIndex = -1;
      returnUncalledBet();
      board.addAll(deck.deal(Street.RIVER.boardCards() - board.size()));
      street = Street.RIVER;
      settleShowdown();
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
    board.clear();
    deck = null;
    street = null;
    status = RoomStatus.WAITING;
    deadline = null;
    matchKey = null;
    handNumber = 0;
    buttonIndex = -1;
    smallBlindIndex = -1;
    bigBlindIndex = -1;
    actorIndex = -1;
    currentBet = 0;
    runningOut = false;
    phaseId++;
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
        .filter(s -> s.isHuman() && status != RoomStatus.WAITING)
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
    phaseId++;
  }

  // --- Views -----------------------------------------------------------------------------

  /** Marks a change: bumps the version clients use to order snapshots. */
  public void touch(Instant now) {
    version++;
    lastActivity = now;
    refreshSummary();
  }

  public RoomSnapshot snapshot(Instant now) {
    boolean waiting = status == RoomStatus.WAITING;
    List<PlayerView> players = seats.stream()
        .map(s -> new PlayerView(s.playerId(), s.userId(), s.name(), s.isBot(),
            s.isConnected() && !s.hasLeft(), s.rating(), s.stack(), s.bet(), s.isInHand(),
            s.hasFolded(), s.isAllIn(), s.isHuman() && s.isSittingOut(), s.lastAction(),
            cardsPublic(s) ? s.holeCards() : null))
        .toList();
    HandResult showdown = status == RoomStatus.SHOWDOWN ? handLog.get(handLog.size() - 1) : null;
    return new RoomSnapshot(code, name, hostPlayerId, maxPlayers, totalHands, smallBlind(),
        bigBlind, buyIn(), status, closed, version, handNumber, street, List.copyOf(board),
        showdown != null ? showdown.pot() : pot(), currentBet,
        waiting ? null : idAt(buttonIndex), waiting ? null : idAt(smallBlindIndex),
        waiting ? null : idAt(bigBlindIndex), turn(),
        deadline == null ? null : deadline.toEpochMilli(), now.toEpochMilli(), players,
        showdown, finalStandings);
  }

  /**
   * Hole cards are public only once betting is over for good: while an all-in board is run
   * out, and at showdown for the seats that had to show.
   */
  private boolean cardsPublic(Seat seat) {
    return switch (status) {
      case PLAYING -> runningOut && seat.isLive();
      case SHOWDOWN -> seat.hasShown();
      case WAITING -> false;
    };
  }

  private String idAt(int index) {
    return index < 0 || index >= seats.size() ? null : seats.get(index).playerId();
  }

  /** The decision being waited for, or {@code null} when nobody is to act. */
  public TurnOptions turn() {
    Seat seat = actor();
    if (seat == null) {
      return null;
    }
    int owed = currentBet - seat.bet();
    int allIn = seat.bet() + seat.stack();
    boolean someoneToAnswer = seats.stream().anyMatch(s -> s != seat && s.canAct());
    boolean canRaise = !seat.hasActed() && seat.stack() > owed && someoneToAnswer;
    return new TurnOptions(actionId, seat.playerId(), Math.min(owed, seat.stack()), canRaise,
        Math.min(currentBet + raiseSize, allIn), allIn);
  }

  /** The seat whose turn it is, or {@code null}. */
  public Seat actor() {
    return status == RoomStatus.PLAYING && actorIndex >= 0 ? seats.get(actorIndex) : null;
  }

  /** The user's private cards for the current hand, or {@code null} if they hold none. */
  public HandView handOf(long userId) {
    return seatOfUser(userId)
        .filter(s -> status != RoomStatus.WAITING && s.isInHand())
        .map(s -> {
          if (board.size() < Street.FLOP.boardCards()) {
            // Before the flop two cards are either a pair or just a high card.
            List<Card> hole = s.holeCards();
            Card first = hole.get(0);
            Card second = hole.get(1);
            if (first.rank() == second.rank()) {
              return new HandView(code, handNumber, hole, HandRank.PAIR, hole);
            }
            Card high = first.rank().getRankValue() >= second.rank().getRankValue()
                ? first : second;
            return new HandView(code, handNumber, hole, HandRank.HIGH_CARD, List.of(high));
          }
          List<Card> cards = new ArrayList<>(s.holeCards());
          cards.addAll(board);
          Hand best = HandEvaluator.evaluate(cards);
          return new HandView(code, handNumber, s.holeCards(), best.rank(), best.cards());
        })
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
        code, name, hostName, seats.size(), maxPlayers, totalHands, bigBlind, status);
  }

  // --- Table geometry --------------------------------------------------------------------

  private int next(int index) {
    return (index + 1) % seats.size();
  }

  /** The first seat with chips after {@code index}, going round the table. */
  private int nextFunded(int index) {
    int candidate = index;
    for (int i = 0; i < seats.size(); i++) {
      candidate = next(candidate);
      if (seats.get(candidate).stack() > 0) {
        return candidate;
      }
    }
    throw new IllegalStateException("No seat has chips");
  }

  /** Every seat with chips, starting left of {@code index} and ending with it. */
  private List<Integer> fundedAfter(int index) {
    List<Integer> order = new ArrayList<>();
    int candidate = index;
    for (int i = 0; i < seats.size(); i++) {
      candidate = next(candidate);
      if (seats.get(candidate).stack() > 0) {
        order.add(candidate);
      }
    }
    return order;
  }

  /** How many seats left of the button a seat is; the button itself is furthest. */
  private int distanceFromButton(Seat seat) {
    int distance = Math.floorMod(seats.indexOf(seat) - buttonIndex, seats.size());
    return distance == 0 ? seats.size() : distance;
  }

  private int liveSeats() {
    return (int) seats.stream().filter(Seat::isLive).count();
  }

  private int seatsAbleToAct() {
    return (int) seats.stream().filter(Seat::canAct).count();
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
    return status == RoomStatus.PLAYING
        ? seats.stream().filter(Seat::isInHand).mapToInt(Seat::committed).sum()
        : 0;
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

  public RoomStatus status() {
    return status;
  }

  public boolean isClosed() {
    return closed;
  }

  public int handNumber() {
    return handNumber;
  }

  public Street street() {
    return street;
  }

  public List<Card> board() {
    return List.copyOf(board);
  }

  public int currentBet() {
    return currentBet;
  }

  /** True while an all-in board is being dealt out with the hands face up. */
  public boolean isRunningOut() {
    return status == RoomStatus.PLAYING && runningOut;
  }

  /** Whether the hand just settled ended without a showdown. */
  public boolean wasUncontested() {
    return uncontested;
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
    return phaseId;
  }

  /**
   * Whether timers still have to be set up for the current phase. Returns true once per
   * phase, so re-examining a room that has not moved on never restarts its clock.
   */
  public boolean claimPhaseForTimers() {
    if (timedPhaseId == phaseId) {
      return false;
    }
    timedPhaseId = phaseId;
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
