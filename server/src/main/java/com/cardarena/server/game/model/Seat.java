package com.cardarena.server.game.model;

import com.cardarena.engine.card.Card;
import java.util.List;

/**
 * One player's place at a table. Mutable, and only ever touched while the owning
 * {@link GameRoom}'s lock is held.
 */
public final class Seat {

  private final String playerId;
  private final Long userId;
  private final String name;
  private final boolean bot;
  private int rating;
  private boolean connected;
  private boolean left;
  private boolean away;

  // Match state
  private int stack;
  private int bustedAtHand;
  private int shoves;
  private boolean shovedThisHand;

  // Hand state
  private List<Card> holeCards = List.of();
  private boolean inHand;
  private boolean folded;
  private boolean allIn;
  private boolean shown;
  private boolean acted;
  private int bet;
  private int committed;
  private SeatAction lastAction;

  private Seat(String playerId, Long userId, String name, boolean bot, int rating,
      boolean connected) {
    this.playerId = playerId;
    this.userId = userId;
    this.name = name;
    this.bot = bot;
    this.rating = rating;
    this.connected = connected;
  }

  static Seat human(long userId, String name, int rating, boolean connected) {
    return new Seat(playerIdOf(userId), userId, name, false, rating, connected);
  }

  static Seat bot(String playerId, String name, int rating) {
    return new Seat(playerId, null, name, true, rating, true);
  }

  /** The seat identifier used for a registered user. */
  public static String playerIdOf(long userId) {
    return "u" + userId;
  }

  // --- Match and hand lifecycle ----------------------------------------------------------

  void resetForMatch(int startingStack) {
    stack = startingStack;
    bustedAtHand = 0;
    clearHand();
    shoves = 0;
  }

  void leaveTable() {
    stack = 0;
    bustedAtHand = 0;
    clearHand();
    shoves = 0;
  }

  void clearHand() {
    if (shovedThisHand) {
      shoves++;
      shovedThisHand = false;
    }
    holeCards = List.of();
    inHand = false;
    folded = false;
    allIn = false;
    shown = false;
    acted = false;
    bet = 0;
    committed = 0;
    lastAction = null;
  }

  /** Deals the seat into a new hand. */
  void deal(List<Card> cards) {
    clearHand();
    holeCards = List.copyOf(cards);
    inHand = true;
  }

  /** Starts a new betting round: bets are swept into the pot and everyone may act again. */
  void newStreet() {
    bet = 0;
    acted = false;
    if (!folded) {
      lastAction = null;
    }
  }

  /** Moves chips from the stack into the pot. The caller never asks for more than is there. */
  void commit(int chips) {
    if (chips < 0 || chips > stack) {
      throw new IllegalStateException(name + " cannot put in " + chips + " of " + stack);
    }
    stack -= chips;
    bet += chips;
    committed += chips;
    if (stack == 0) {
      allIn = true;
    }
  }

  /** Notes that the seat pushed its whole stack in as a big bet or raise this hand. */
  void markShove() {
    shovedThisHand = true;
  }

  /**
   * In how many earlier hands of this match the seat moved all-in as a big bet or raise.
   * Bots read it as a tell: someone who shoves hand after hand cannot always have it.
   */
  public int shoves() {
    return shoves;
  }

  /** Takes back the part of a bet nobody could match. */
  void refund(int chips) {
    stack += chips;
    committed -= chips;
    bet = Math.max(0, bet - chips);
    allIn = false;
  }

  void win(int chips) {
    stack += chips;
  }

  void fold() {
    folded = true;
    lastAction = new SeatAction(ActionType.FOLD, 0);
  }

  void record(ActionType type) {
    boolean chipsIn = type != ActionType.CHECK && type != ActionType.FOLD;
    lastAction = new SeatAction(type, chipsIn ? bet : 0);
  }

  void setActed(boolean acted) {
    this.acted = acted;
  }

  void show() {
    shown = true;
  }

  void sweepBet() {
    bet = 0;
  }

  void markBusted(int handNumber) {
    if (bustedAtHand == 0) {
      bustedAtHand = handNumber;
    }
  }

  // --- Presence --------------------------------------------------------------------------

  void setRating(int rating) {
    this.rating = rating;
  }

  void setConnected(boolean connected) {
    this.connected = connected;
    if (connected) {
      away = false;
    }
  }

  void setAway(boolean away) {
    this.away = away;
  }

  void markLeft() {
    this.left = true;
    this.connected = false;
  }

  // --- Accessors -------------------------------------------------------------------------

  public String playerId() {
    return playerId;
  }

  /** The account behind this seat, or {@code null} for a bot. */
  public Long userId() {
    return userId;
  }

  public String name() {
    return name;
  }

  public boolean isBot() {
    return bot;
  }

  public boolean isHuman() {
    return !bot;
  }

  public int rating() {
    return rating;
  }

  public boolean isConnected() {
    return connected;
  }

  /** True once a human has walked away mid-match. */
  public boolean hasLeft() {
    return left;
  }

  /**
   * Whether the server plays this human's turns for them, always checking or folding:
   * they left the match, or have been disconnected for too long.
   */
  public boolean isSittingOut() {
    return left || away;
  }

  /** Whether the server, not a person, makes this seat's decisions. */
  public boolean isAutopilot() {
    return bot || left || away;
  }

  /** Chips behind: on the table but not yet bet. */
  public int stack() {
    return stack;
  }

  /** The hand in which this seat lost its last chip, or 0 if it still has some. */
  public int bustedAtHand() {
    return bustedAtHand;
  }

  /** The two private cards, or an empty list when the seat is not in a hand. */
  public List<Card> holeCards() {
    return holeCards;
  }

  /** Whether the seat was dealt into the current hand. */
  public boolean isInHand() {
    return inHand;
  }

  public boolean hasFolded() {
    return folded;
  }

  public boolean isAllIn() {
    return allIn;
  }

  /** Still contesting the pot: dealt in and not folded. */
  public boolean isLive() {
    return inHand && !folded;
  }

  /** Able to make a decision: still in the hand with chips left to bet. */
  public boolean canAct() {
    return inHand && !folded && !allIn;
  }

  /** Whether the seat's hole cards were turned face up at showdown. */
  public boolean hasShown() {
    return shown;
  }

  /** Whether the seat has acted since betting was last opened to it. */
  public boolean hasActed() {
    return acted;
  }

  /** Chips put in on the current street. */
  public int bet() {
    return bet;
  }

  /** Chips put in over the whole hand. */
  public int committed() {
    return committed;
  }

  public SeatAction lastAction() {
    return lastAction;
  }
}
