import type {
  Card,
  HandEntry,
  HandResult,
  HandView,
  PlayerView,
  RoomSnapshot,
  TurnOptions,
} from '../types'

/**
 * Fixtures shared by the tests: one three-handed table (jade, Ada and a bot) at 5/10 with
 * jade on the button. Every builder takes overrides, so a test states only what it is about.
 */

export const card = (rank: Card['rank'], suit: Card['suit'] = 'SPADES'): Card => ({ rank, suit })

const NAMES: Record<string, string> = { u1: 'jade', u2: 'Ada', b1: 'Bo' }

export function player(playerId: string, overrides: Partial<PlayerView> = {}): PlayerView {
  const bot = playerId.startsWith('b')
  return {
    playerId,
    userId: bot ? null : Number(playerId.slice(1)),
    name: NAMES[playerId] ?? playerId,
    bot,
    connected: true,
    rating: 1000,
    stack: 500,
    bet: 0,
    inHand: true,
    folded: false,
    allIn: false,
    sittingOut: false,
    lastAction: null,
    holeCards: null,
    ...overrides,
  }
}

/** A decision for jade: 20 to call, raises from 40 up to a 500 stack. */
export function turn(overrides: Partial<TurnOptions> = {}): TurnOptions {
  return {
    actionId: 7,
    playerId: 'u1',
    toCall: 20,
    canRaise: true,
    minRaiseTo: 40,
    maxRaiseTo: 500,
    ...overrides,
  }
}

/** A hand in progress, before the flop, with nobody to act unless a turn is given. */
export function snapshot(overrides: Partial<RoomSnapshot> = {}): RoomSnapshot {
  return {
    code: 'ABC234',
    name: 'Test table',
    hostPlayerId: 'u1',
    maxPlayers: 6,
    totalHands: 10,
    smallBlind: 5,
    bigBlind: 10,
    buyIn: 500,
    status: 'PLAYING',
    closed: false,
    version: 1,
    handNumber: 1,
    street: 'PREFLOP',
    board: [],
    pot: 15,
    currentBet: 10,
    dealerId: 'u1',
    smallBlindId: 'u2',
    bigBlindId: 'b1',
    turn: null,
    deadlineEpochMs: null,
    serverTimeEpochMs: 1_000_000,
    players: [player('u1'), player('u2'), player('b1')],
    showdown: null,
    finalStandings: null,
    ...overrides,
  }
}

/** Jade's hole cards for hand 1: the ace of spades and the king of hearts. */
export function handView(overrides: Partial<HandView> = {}): HandView {
  return {
    roomCode: 'ABC234',
    handNumber: 1,
    cards: [card('ACE'), card('KING', 'HEARTS')],
    handRank: null,
    bestCards: null,
    ...overrides,
  }
}

/** One seat's line of a finished hand; by default a hand that was never shown. */
export function entry(playerId: string, overrides: Partial<HandEntry> = {}): HandEntry {
  return {
    playerId,
    name: NAMES[playerId] ?? playerId,
    bot: playerId.startsWith('b'),
    folded: false,
    shown: false,
    cards: null,
    handRank: null,
    bestCards: null,
    winner: false,
    won: 0,
    chips: 0,
    ...overrides,
  }
}

export function handResult(overrides: Partial<HandResult> = {}): HandResult {
  return {
    handNumber: 1,
    board: [],
    pot: 30,
    pots: [{ amount: 30, winnerIds: ['u1'] }],
    entries: [],
    ...overrides,
  }
}
