package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import com.cardarena.engine.card.Deck;
import com.cardarena.engine.hand.Hand;
import com.cardarena.engine.hand.HandEvaluator;
import com.cardarena.engine.hand.HandRank;
import com.cardarena.server.game.dto.HandView;
import com.cardarena.server.game.dto.TurnOptions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * One hand of No-Limit Texas Hold'em, from the deal to the last pot: the blinds, whose turn
 * it is and what they may bet, the streets, an all-in run-out and the showdown.
 *
 * <p>A hand plays on the seats of its {@link GameRoom}, which stay the same for the whole
 * match, and moves chips only between those seats and the pot. Until it is settled it is in
 * one of two states: one seat owes a decision ({@link #turn()}), or nobody can bet any more
 * and {@link #advanceRunout()} deals the rest of the board. Once {@link #isSettled()} it
 * never changes again and {@link #result()} says who won what.
 *
 * <p>Like the room it is not thread-safe: the room's lock guards it.
 */
final class HoldemHand {

  /** An all-in bet or raise of at least this many big blinds counts as a shove. */
  static final int SHOVE_BIG_BLINDS = 10;

  private final List<Seat> seats;
  private final int number;
  private final int bigBlind;
  private final Deck deck;
  private final Sequence actionIds;
  private final Sequence phases;
  private final List<Card> board = new ArrayList<>();
  private final int buttonIndex;
  private final int smallBlindIndex;
  private final int bigBlindIndex;

  private Street street = Street.PREFLOP;
  private int actorIndex = -1;
  /** The highest bet on this street: what every seat must match to stay in. */
  private int currentBet;
  /** Size of the last full bet or raise; the next raise must be at least this much more. */
  private int raiseSize;
  /** The bet level at which betting was last (re)opened to everyone. */
  private int reopenLevel;
  private boolean runningOut;
  private boolean uncontested;
  private boolean viewsChanged = true;
  private HandResult result;

  private HoldemHand(List<Seat> seats, Deck deck, int previousButton, int number, int bigBlind,
      Sequence actionIds, Sequence phases) {
    this.seats = seats;
    this.deck = deck;
    this.number = number;
    this.bigBlind = bigBlind;
    this.actionIds = actionIds;
    this.phases = phases;
    for (Seat seat : seats) {
      seat.clearHand();
    }
    buttonIndex = TableRing.nextFunded(seats, previousButton);
    List<Integer> order = TableRing.fundedAfter(seats, buttonIndex);
    if (order.size() == 2) {
      // Heads-up the button posts the small blind and acts first before the flop.
      smallBlindIndex = buttonIndex;
      bigBlindIndex = order.get(0);
    } else {
      smallBlindIndex = order.get(0);
      bigBlindIndex = order.get(1);
    }
    for (int index : order) {
      seats.get(index).deal(deck.deal(GameRoom.HOLE_CARDS));
    }
    postBlind(seats.get(smallBlindIndex), bigBlind / 2, ActionType.SMALL_BLIND);
    postBlind(seats.get(bigBlindIndex), bigBlind, ActionType.BIG_BLIND);
    // The price to stay in is the full big blind even if the blind itself came up short.
    currentBet = bigBlind;
    raiseSize = bigBlind;
    reopenLevel = bigBlind;
  }

  /**
   * Starts a hand: moves the button on from {@code previousButton}, posts the blinds, deals
   * two cards to every seat with chips (starting left of the button) and opens the betting.
   *
   * @param seats     the room's seats; at least two must have chips
   * @param number    this hand's number in the match, counting from 1
   * @param actionIds numbers the turns, so an answer to an earlier turn can be told apart
   * @param phases    moved on whenever the hand starts waiting for something new
   */
  static HoldemHand deal(List<Seat> seats, Deck deck, int previousButton, int number,
      int bigBlind, Sequence actionIds, Sequence phases) {
    HoldemHand hand =
        new HoldemHand(seats, deck, previousButton, number, bigBlind, actionIds, phases);
    phases.next();
    hand.continueBetting(hand.next(hand.bigBlindIndex));
    return hand;
  }

  private void postBlind(Seat seat, int blind, ActionType type) {
    seat.commit(Math.min(blind, seat.stack()));
    seat.record(seat.isAllIn() ? ActionType.ALL_IN : type);
  }

  // --- Decisions -------------------------------------------------------------------------

  /**
   * A player's decision on their turn. Nothing the client sends is trusted: it must be this
   * seat's turn, the action must answer the turn currently open, and the move must be legal
   * for the chips on the table.
   *
   * @param amount for a raise (or opening bet), the total street bet to raise to
   */
  void act(Seat seat, long answeredActionId, ActionType type, int amount) {
    if (actor() != seat) {
      throw new GameRuleException("It is not your turn");
    }
    if (answeredActionId != actionIds.value()) {
      throw new GameRuleException("That action is out of date");
    }
    apply(seat, type, amount);
  }

  /**
   * Makes the decision for the seat whose turn it is when nobody is sitting there: a bot
   * plays its strategy, an absent player checks if that is free and otherwise folds. Does
   * nothing if the seat to act is a present human.
   */
  void actForAutopilot(Random random) {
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
  void actOnTimeout() {
    Seat seat = actor();
    if (seat != null) {
      checkOrFold(seat);
    }
  }

  private void checkOrFold(Seat seat) {
    apply(seat, currentBet > seat.bet() ? ActionType.FOLD : ActionType.CHECK, 0);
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
    phases.next();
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

  // --- Betting rounds --------------------------------------------------------------------

  /**
   * Hands the turn to the next seat that owes a decision, scanning from {@code from}; if
   * nobody does, the betting round is over.
   */
  private void continueBetting(int from) {
    int index = from;
    for (int i = 0; i < seats.size(); i++) {
      if (owesDecision(seats.get(index))) {
        actorIndex = index;
        actionIds.next();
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
      phases.next();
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
    viewsChanged = true;
    phases.next();
  }

  /**
   * One step of an all-in run-out: deals the next street, or settles the hand once the
   * river is out.
   */
  void advanceRunout() {
    if (street == Street.RIVER) {
      settleShowdown();
    } else {
      dealNextStreet();
    }
  }

  /** Folds a seat whose player is gone, whether or not it is that seat's turn. */
  void foldAbsent(Seat seat) {
    if (isSettled() || !seat.canAct()) {
      return;
    }
    if (actor() == seat) {
      apply(seat, ActionType.FOLD, 0);
      return;
    }
    seat.fold();
    if (liveSeats() == 1) {
      phases.next();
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
      phases.next();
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

  // --- Settling --------------------------------------------------------------------------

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

  /** Turns up every hand still in and awards the pots. */
  private void settleShowdown() {
    actorIndex = -1;
    int pot = pot();
    Showdown.Award award = Showdown.award(seats, board, buttonIndex);
    award.hands().keySet().forEach(Seat::show);
    uncontested = false;
    finishHand(pot, award.pots(), award.won(), award.hands());
  }

  /**
   * Settles a hand that nobody is left to play: the rest of the board is dealt and the pots
   * awarded on the spot. Chips already bet are never refunded - a refund would let a player
   * who is losing walk out to undo their losses.
   */
  void settleNow() {
    actorIndex = -1;
    returnUncalledBet();
    board.addAll(deck.deal(Street.RIVER.boardCards() - board.size()));
    street = Street.RIVER;
    settleShowdown();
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
        seat.markBusted(number);
      }
    }
    result = new HandResult(number, List.copyOf(board), pot, List.copyOf(pots),
        List.copyOf(entries));
    runningOut = false;
    currentBet = 0;
    phases.next();
  }

  // --- What the table can see ------------------------------------------------------------

  /** The decision being waited for, or {@code null} when nobody is to act. */
  TurnOptions turn() {
    Seat seat = actor();
    if (seat == null) {
      return null;
    }
    int owed = currentBet - seat.bet();
    int allIn = seat.bet() + seat.stack();
    boolean someoneToAnswer = seats.stream().anyMatch(s -> s != seat && s.canAct());
    boolean canRaise = !seat.hasActed() && seat.stack() > owed && someoneToAnswer;
    return new TurnOptions(actionIds.value(), seat.playerId(), Math.min(owed, seat.stack()),
        canRaise, Math.min(currentBet + raiseSize, allIn), allIn);
  }

  /** The seat whose turn it is, or {@code null}. */
  Seat actor() {
    return !isSettled() && actorIndex >= 0 ? seats.get(actorIndex) : null;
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

  /**
   * A seat's private view of its own cards, with the best hand they make so far. Before the
   * flop two cards are either a pair or just a high card.
   */
  HandView viewFor(String roomCode, Seat seat) {
    List<Card> hole = seat.holeCards();
    if (board.size() < Street.FLOP.boardCards()) {
      Card first = hole.get(0);
      Card second = hole.get(1);
      if (first.rank() == second.rank()) {
        return new HandView(roomCode, number, hole, HandRank.PAIR, hole);
      }
      Card high = first.rank().getRankValue() >= second.rank().getRankValue() ? first : second;
      return new HandView(roomCode, number, hole, HandRank.HIGH_CARD, List.of(high));
    }
    List<Card> cards = new ArrayList<>(hole);
    cards.addAll(board);
    Hand best = HandEvaluator.evaluate(cards);
    return new HandView(roomCode, number, hole, best.rank(), best.cards());
  }

  /**
   * Whether private hands changed (the deal, or new board cards) since this was last asked.
   * Asking resets it.
   */
  boolean takeViewsChanged() {
    boolean changed = viewsChanged;
    viewsChanged = false;
    return changed;
  }

  /** Every chip in the middle: all bets of the hand so far, the current street included. */
  int pot() {
    return seats.stream().filter(Seat::isInHand).mapToInt(Seat::committed).sum();
  }

  boolean isSettled() {
    return result != null;
  }

  /** Who won what, or {@code null} while the hand is still being played. */
  HandResult result() {
    return result;
  }

  /** True while an all-in board is being dealt out with the hands face up. */
  boolean isRunningOut() {
    return !isSettled() && runningOut;
  }

  /** Whether the hand ended without a showdown. */
  boolean wasUncontested() {
    return uncontested;
  }

  Street street() {
    return street;
  }

  List<Card> board() {
    return List.copyOf(board);
  }

  int currentBet() {
    return currentBet;
  }

  int buttonIndex() {
    return buttonIndex;
  }

  String buttonId() {
    return seats.get(buttonIndex).playerId();
  }

  String smallBlindId() {
    return seats.get(smallBlindIndex).playerId();
  }

  String bigBlindId() {
    return seats.get(bigBlindIndex).playerId();
  }

  private int next(int index) {
    return TableRing.next(seats, index);
  }

  private int liveSeats() {
    return (int) seats.stream().filter(Seat::isLive).count();
  }

  private int seatsAbleToAct() {
    return (int) seats.stream().filter(Seat::canAct).count();
  }
}
