import { describe, expect, it } from 'vitest'
import type { ActionType, Card, HandEntry, PlayerView, RoomSnapshot, TurnOptions } from '../types'
import { cuesFor } from './cues'

const card = (rank: Card['rank'], suit: Card['suit'] = 'SPADES'): Card => ({ rank, suit })

function player(playerId: string, action: [ActionType, number] | null = null): PlayerView {
  return {
    playerId,
    userId: null,
    name: playerId,
    bot: false,
    connected: true,
    rating: 1000,
    stack: 500,
    bet: 0,
    inHand: true,
    folded: action?.[0] === 'FOLD',
    allIn: action?.[0] === 'ALL_IN',
    sittingOut: false,
    lastAction: action === null ? null : { type: action[0], amount: action[1] },
    holeCards: null,
  }
}

function turn(playerId: string, actionId: number): TurnOptions {
  return { actionId, playerId, toCall: 0, canRaise: true, minRaiseTo: 10, maxRaiseTo: 500 }
}

function snapshot(version: number, overrides: Partial<RoomSnapshot> = {}): RoomSnapshot {
  return {
    code: 'ABC234',
    name: 'Test table',
    hostPlayerId: 'u1',
    maxPlayers: 4,
    totalHands: 10,
    smallBlind: 5,
    bigBlind: 10,
    buyIn: 500,
    status: 'PLAYING',
    closed: false,
    version,
    handNumber: 1,
    street: 'PREFLOP',
    board: [],
    pot: 15,
    currentBet: 10,
    dealerId: 'u1',
    smallBlindId: 'u1',
    bigBlindId: 'u2',
    turn: null,
    deadlineEpochMs: null,
    serverTimeEpochMs: 1_000_000,
    players: [player('u1'), player('u2')],
    showdown: null,
    finalStandings: null,
    ...overrides,
  }
}

function entry(playerId: string, winner: boolean): HandEntry {
  return {
    playerId,
    name: playerId,
    bot: false,
    folded: false,
    shown: false,
    cards: null,
    handRank: null,
    bestCards: null,
    winner,
    won: winner ? 30 : 0,
    chips: winner ? 15 : -15,
  }
}

describe('table sound cues', () => {
  it('stays quiet for the first snapshot a page sees', () => {
    expect(cuesFor(null, snapshot(5), 'u1')).toEqual([])
  })

  it('ignores a snapshot that is not newer, or belongs to another table', () => {
    expect(cuesFor(snapshot(5), snapshot(5, { pot: 99 }), 'u1')).toEqual([])
    expect(cuesFor(snapshot(5), snapshot(4), 'u1')).toEqual([])
    expect(cuesFor(snapshot(5), snapshot(6, { code: 'OTHER1' }), 'u1')).toEqual([])
  })

  it('deals when a hand starts, without a sound for the blinds', () => {
    const waiting = snapshot(1, { status: 'WAITING', handNumber: 0, street: null })
    const dealt = snapshot(2, {
      players: [player('u1', ['SMALL_BLIND', 5]), player('u2', ['BIG_BLIND', 10])],
      turn: turn('u2', 1),
    })
    expect(cuesFor(waiting, dealt, 'u1')).toEqual(['deal'])
    expect(cuesFor(waiting, dealt, 'u2')).toEqual(['deal', 'turn'])
  })

  it('deals again when the next hand follows a showdown', () => {
    const showdown = snapshot(8, { status: 'SHOWDOWN' })
    expect(cuesFor(showdown, snapshot(9, { handNumber: 2 }), 'u1')).toEqual(['deal'])
  })

  it.each([
    ['CHECK', 0, 'check'],
    ['CALL', 10, 'chips'],
    ['BET', 20, 'chips'],
    ['RAISE', 40, 'chips'],
    ['ALL_IN', 500, 'allIn'],
    ['FOLD', 0, 'fold'],
  ] as const)('plays %s as %s', (type, amount, cue) => {
    const before = snapshot(3, { turn: turn('u1', 1) })
    const after = snapshot(4, { players: [player('u1', [type, amount]), player('u2')], turn: turn('u2', 2) })
    expect(cuesFor(before, after, 'u9')).toEqual([cue])
  })

  it('does not repeat an action that has not changed', () => {
    const before = snapshot(3, { players: [player('u1', ['CALL', 10]), player('u2')] })
    const after = snapshot(4, { players: [player('u1', ['CALL', 10]), player('u2', ['CHECK', 0])] })
    expect(cuesFor(before, after, 'u9')).toEqual(['check'])
  })

  it('hears a second raise by the same seat as a new action', () => {
    const before = snapshot(3, { players: [player('u1', ['RAISE', 40]), player('u2')] })
    const after = snapshot(4, { players: [player('u1', ['RAISE', 120]), player('u2')] })
    expect(cuesFor(before, after, 'u9')).toEqual(['chips'])
  })

  it('plays only the loudest action when several seats moved in one snapshot', () => {
    const before = snapshot(3, { players: [player('u1'), player('u2'), player('u3')] })
    const after = snapshot(4, {
      players: [player('u1', ['FOLD', 0]), player('u2', ['ALL_IN', 500]), player('u3', ['CALL', 500])],
    })
    expect(cuesFor(before, after, 'u9')).toEqual(['allIn'])
  })

  it('tells the viewer when it becomes their turn', () => {
    const before = snapshot(3, { turn: turn('u1', 1) })
    const after = snapshot(4, { players: [player('u1', ['CALL', 10]), player('u2')], turn: turn('u2', 2) })
    expect(cuesFor(before, after, 'u2')).toEqual(['chips', 'turn'])
    // The same decision arriving again (say after a chat-triggered refresh) is not announced twice.
    expect(cuesFor(after, snapshot(5, { players: after.players, turn: turn('u2', 2) }), 'u2')).toEqual([])
  })

  it('plays the closing call and then the flop', () => {
    const before = snapshot(3, { pot: 25, turn: turn('u2', 2) })
    const flop = snapshot(4, {
      street: 'FLOP',
      pot: 40,
      board: [card('ACE'), card('KING'), card('TWO')],
      turn: turn('u2', 3),
    })
    expect(cuesFor(before, flop, 'u1')).toEqual(['chips', 'flop'])
  })

  it('plays a closing check and then a single card for the turn and river', () => {
    const flop = snapshot(4, { street: 'FLOP', pot: 40, board: [card('ACE'), card('KING'), card('TWO')], turn: turn('u1', 4) })
    const turnCard = snapshot(5, { street: 'TURN', pot: 40, board: [...flop.board, card('NINE')], turn: turn('u2', 5) })
    expect(cuesFor(flop, turnCard, 'u9')).toEqual(['check', 'card'])
  })

  it('only flips cards during an all-in run-out', () => {
    const flop = snapshot(4, { street: 'FLOP', pot: 1000, board: [card('ACE'), card('KING'), card('TWO')] })
    const turnCard = snapshot(5, { street: 'TURN', pot: 1000, board: [...flop.board, card('NINE')] })
    expect(cuesFor(flop, turnCard, 'u1')).toEqual(['card'])
  })

  it('celebrates the pot when the viewer wins it and just moves the chips otherwise', () => {
    const before = snapshot(6, { street: 'RIVER', turn: turn('u1', 9) })
    const showdown = snapshot(7, {
      status: 'SHOWDOWN',
      showdown: { handNumber: 1, board: [], pot: 30, pots: [{ amount: 30, winnerIds: ['u1'] }], entries: [entry('u1', true), entry('u2', false)] },
    })
    expect(cuesFor(before, showdown, 'u1')).toEqual(['win'])
    expect(cuesFor(before, showdown, 'u2')).toEqual(['pot'])
    expect(cuesFor(before, showdown, null)).toEqual(['pot'])
  })

  it('is silent when the match ends and the table goes back to waiting', () => {
    const showdown = snapshot(7, { status: 'SHOWDOWN' })
    expect(cuesFor(showdown, snapshot(8, { status: 'WAITING', street: null }), 'u1')).toEqual([])
  })
})
