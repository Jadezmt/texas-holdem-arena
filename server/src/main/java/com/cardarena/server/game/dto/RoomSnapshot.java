package com.cardarena.server.game.dto;

import com.cardarena.engine.card.Card;
import com.cardarena.server.game.model.HandResult;
import com.cardarena.server.game.model.RoomStatus;
import com.cardarena.server.game.model.SeatAction;
import com.cardarena.server.game.model.Standing;
import com.cardarena.server.game.model.Street;
import java.util.List;

/**
 * The complete public state of a room. Every change publishes a fresh snapshot rather than
 * a delta, so a client that misses a message or reconnects recovers on the next one.
 *
 * @param totalHands        hands a match lasts, unless it ends early
 * @param buyIn             chips each player puts on the table to start a match, which is
 *                          also every seat's starting stack
 * @param version           increases with every published change; clients drop older ones
 * @param handNumber        the hand being played; 0 before the first hand of a match
 * @param street            the betting round reached; {@code null} while waiting
 * @param board             the community cards dealt so far
 * @param pot               every chip in the middle, bets of the current street included
 * @param currentBet        the highest bet on the current street
 * @param turn              the decision being waited for; {@code null} when nobody is to act
 * @param deadlineEpochMs   when the current turn, run-out step or showdown pause ends
 * @param serverTimeEpochMs server clock at publish time, so clients can correct for skew
 * @param players           every seat, in seat order
 * @param showdown          the settled hand, only during {@code SHOWDOWN}
 * @param finalStandings    result of the most recent match, once one has finished
 * @param closed            true in the last snapshot a room ever publishes
 */
public record RoomSnapshot(
    String code,
    String name,
    String hostPlayerId,
    int maxPlayers,
    int totalHands,
    int smallBlind,
    int bigBlind,
    int buyIn,
    RoomStatus status,
    boolean closed,
    long version,
    int handNumber,
    Street street,
    List<Card> board,
    int pot,
    int currentBet,
    String dealerId,
    String smallBlindId,
    String bigBlindId,
    TurnOptions turn,
    Long deadlineEpochMs,
    long serverTimeEpochMs,
    List<PlayerView> players,
    HandResult showdown,
    List<Standing> finalStandings) {

  /**
   * @param stack      chips behind; 0 while waiting
   * @param bet        chips put in on the current street
   * @param inHand     whether the seat was dealt into the current hand
   * @param sittingOut the seat's player left or has been disconnected too long, so the
   *                   server checks or folds for them
   * @param lastAction the seat's latest action on this street; a fold stays until the hand
   *                   ends
   * @param holeCards  the seat's two cards, only once they are public: during an all-in
   *                   run-out, and at showdown for the seats that showed. Otherwise
   *                   {@code null} - a snapshot is broadcast to the whole table.
   */
  public record PlayerView(
      String playerId,
      Long userId,
      String name,
      boolean bot,
      boolean connected,
      int rating,
      int stack,
      int bet,
      boolean inHand,
      boolean folded,
      boolean allIn,
      boolean sittingOut,
      SeatAction lastAction,
      List<Card> holeCards) {
  }
}
