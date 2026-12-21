import { describe, expect, it } from 'vitest'
import type { HandView, RoomSnapshot } from '../types'
import {
  currentHand,
  initialRoomState,
  isNewerSnapshot,
  remainingMs,
  roomReducer,
  type RoomState,
} from './roomState'

function snapshot(overrides: Partial<RoomSnapshot> = {}): RoomSnapshot {
  return {
    code: 'ABC234',
    name: 'Test table',
    hostPlayerId: 'u1',
    maxPlayers: 4,
    totalHands: 10,
    smallBlind: 5,
    bigBlind: 10,
    buyIn: 500,
    status: 'WAITING',
    closed: false,
    version: 1,
    handNumber: 0,
    street: null,
    board: [],
    pot: 0,
    currentBet: 0,
    dealerId: null,
    smallBlindId: null,
    bigBlindId: null,
    turn: null,
    deadlineEpochMs: null,
    serverTimeEpochMs: 1_000_000,
    players: [],
    showdown: null,
    finalStandings: null,
    ...overrides,
  }
}

function hand(overrides: Partial<HandView> = {}): HandView {
  return {
    roomCode: 'ABC234',
    handNumber: 1,
    cards: [
      { suit: 'SPADES', rank: 'ACE' },
      { suit: 'HEARTS', rank: 'KING' },
    ],
    handRank: null,
    bestCards: null,
    ...overrides,
  }
}

function push(state: RoomState, next: RoomSnapshot, receivedAt = 1_000_000): RoomState {
  return roomReducer(state, { type: 'snapshot', snapshot: next, receivedAt })
}

describe('isNewerSnapshot', () => {
  it('accepts the first snapshot and strictly higher versions', () => {
    expect(isNewerSnapshot(null, snapshot())).toBe(true)
    expect(isNewerSnapshot(snapshot({ version: 4 }), snapshot({ version: 5 }))).toBe(true)
  })

  it('rejects duplicates and out-of-order snapshots', () => {
    expect(isNewerSnapshot(snapshot({ version: 5 }), snapshot({ version: 5 }))).toBe(false)
    expect(isNewerSnapshot(snapshot({ version: 5 }), snapshot({ version: 3 }))).toBe(false)
  })

  it('accepts any version when the room is a different one', () => {
    const other = snapshot({ code: 'ZZZ999', version: 1 })
    expect(isNewerSnapshot(snapshot({ version: 40 }), other)).toBe(true)
  })
})

describe('roomReducer', () => {
  it('applies snapshots in version order and ignores stale ones', () => {
    let state = push(initialRoomState, snapshot({ version: 2, name: 'second' }))
    state = push(state, snapshot({ version: 1, name: 'first' }))
    expect(state.room?.name).toBe('second')
    state = push(state, snapshot({ version: 3, name: 'third' }))
    expect(state.room?.name).toBe('third')
  })

  it('returns the same state object when a snapshot is dropped', () => {
    const state = push(initialRoomState, snapshot({ version: 2 }))
    expect(push(state, snapshot({ version: 2 }))).toBe(state)
  })

  it('accepts a REST view at the current version, because it carries the hand', () => {
    const playing = snapshot({ version: 7, status: 'PLAYING', handNumber: 1 })
    let state = push(initialRoomState, playing)
    state = roomReducer(state, {
      type: 'view',
      view: { room: playing, hand: hand() },
      receivedAt: 1_000_000,
    })
    expect(currentHand(state)).toEqual(hand())
  })

  it('ignores a REST view older than what the socket already delivered', () => {
    const state = push(initialRoomState, snapshot({ version: 9, name: 'live' }))
    const next = roomReducer(state, {
      type: 'view',
      view: { room: snapshot({ version: 8, name: 'stale' }), hand: null },
      receivedAt: 1_000_000,
    })
    expect(next).toBe(state)
  })

  it('drops the hand when the match ends', () => {
    let state = push(initialRoomState, snapshot({ version: 1, status: 'PLAYING', handNumber: 1 }))
    state = roomReducer(state, { type: 'hand', hand: hand() })
    expect(state.hand).not.toBeNull()
    state = push(state, snapshot({ version: 2, status: 'WAITING', handNumber: 1 }))
    expect(state.hand).toBeNull()
  })

  it('ignores a hand addressed to another room', () => {
    const state = push(initialRoomState, snapshot({ status: 'PLAYING', handNumber: 1 }))
    const next = roomReducer(state, { type: 'hand', hand: hand({ roomCode: 'ZZZ999' }) })
    expect(next).toBe(state)
  })

  it('measures clock skew from the server time on each snapshot', () => {
    const state = push(initialRoomState, snapshot({ serverTimeEpochMs: 5_000 }), 3_500)
    expect(state.clockSkewMs).toBe(1_500)
  })

  it('resets to the initial state', () => {
    const state = push(initialRoomState, snapshot())
    expect(roomReducer(state, { type: 'reset' })).toEqual(initialRoomState)
  })
})

describe('currentHand', () => {
  it('holds back hole cards that arrived before their hand was announced', () => {
    // The server sends hand 2's cards just before the snapshot that opens hand 2.
    let state = push(initialRoomState, snapshot({ version: 5, status: 'SHOWDOWN', handNumber: 1 }))
    state = roomReducer(state, { type: 'hand', hand: hand({ handNumber: 2 }) })
    expect(currentHand(state)).toBeNull()
    state = push(state, snapshot({ version: 6, status: 'PLAYING', handNumber: 2 }))
    expect(currentHand(state)?.handNumber).toBe(2)
  })
})

describe('a hand in progress', () => {
  const ace = { suit: 'SPADES', rank: 'ACE' } as const
  const king = { suit: 'HEARTS', rank: 'KING' } as const

  it('replaces the hole-card view when a new street updates the made hand', () => {
    let state = push(initialRoomState, snapshot({ version: 3, status: 'PLAYING', handNumber: 1, street: 'PREFLOP' }))
    state = roomReducer(state, { type: 'hand', hand: hand() })
    expect(currentHand(state)?.handRank).toBeNull()
    state = roomReducer(state, {
      type: 'hand',
      hand: hand({ handRank: 'PAIR', bestCards: [ace, king] }),
    })
    state = push(state, snapshot({ version: 4, status: 'PLAYING', handNumber: 1, street: 'FLOP' }))
    expect(currentHand(state)?.handRank).toBe('PAIR')
  })

  it('keeps the newest turn when an older snapshot of the same hand arrives late', () => {
    const turn = (actionId: number, playerId: string) => ({
      actionId,
      playerId,
      toCall: 10,
      canRaise: true,
      minRaiseTo: 20,
      maxRaiseTo: 500,
    })
    let state = push(
      initialRoomState,
      snapshot({ version: 12, status: 'PLAYING', handNumber: 2, turn: turn(31, 'u2') }),
    )
    state = push(state, snapshot({ version: 11, status: 'PLAYING', handNumber: 2, turn: turn(30, 'u1') }))
    expect(state.room?.turn?.actionId).toBe(31)
    expect(state.room?.turn?.playerId).toBe('u2')
  })

  it('keeps the hole cards through the showdown of their hand', () => {
    let state = push(initialRoomState, snapshot({ version: 1, status: 'PLAYING', handNumber: 4 }))
    state = roomReducer(state, { type: 'hand', hand: hand({ handNumber: 4 }) })
    state = push(state, snapshot({ version: 2, status: 'SHOWDOWN', handNumber: 4 }))
    expect(currentHand(state)?.cards).toHaveLength(2)
  })
})

describe('remainingMs', () => {
  it('counts down against the server clock, not the local one', () => {
    // Local clock is 2 s behind the server; the deadline is 10 s after the server's "now".
    const state = push(
      initialRoomState,
      snapshot({ status: 'PLAYING', serverTimeEpochMs: 102_000, deadlineEpochMs: 112_000 }),
      100_000,
    )
    expect(remainingMs(state, 100_000)).toBe(10_000)
    expect(remainingMs(state, 104_000)).toBe(6_000)
  })

  it('never goes below zero and is null without a deadline', () => {
    const timed = push(
      initialRoomState,
      snapshot({ serverTimeEpochMs: 100_000, deadlineEpochMs: 101_000 }),
      100_000,
    )
    expect(remainingMs(timed, 200_000)).toBe(0)
    expect(remainingMs(push(initialRoomState, snapshot()), 0)).toBeNull()
  })
})

describe('arriving out of step', () => {
  it('keeps hole cards that arrive before the room itself is known', () => {
    let state = roomReducer(initialRoomState, { type: 'hand', hand: hand() })
    expect(state.hand).toEqual(hand())
    expect(currentHand(state)).toBeNull()

    state = push(state, snapshot({ status: 'PLAYING', handNumber: 1 }))
    expect(currentHand(state)).toEqual(hand())
  })

  it('never shows cards from the table the viewer has just left', () => {
    let state = push(initialRoomState, snapshot({ version: 40, status: 'PLAYING', handNumber: 1 }))
    state = roomReducer(state, { type: 'hand', hand: hand() })

    // Versions are counted per room, so the new room's low number still wins.
    state = push(state, snapshot({ code: 'ZZZ999', version: 2, status: 'PLAYING', handNumber: 1 }))
    expect(state.room?.code).toBe('ZZZ999')
    expect(currentHand(state)).toBeNull()
  })

  it('accepts a REST view of a different room whatever its version', () => {
    const state = push(initialRoomState, snapshot({ version: 40 }))
    const next = roomReducer(state, {
      type: 'view',
      view: { room: snapshot({ code: 'ZZZ999', version: 2, name: 'other' }), hand: null },
      receivedAt: 1_000_000,
    })
    expect(next.room?.name).toBe('other')
  })

  it('does not let a dropped snapshot disturb the clock', () => {
    const live = push(
      initialRoomState,
      snapshot({ version: 9, serverTimeEpochMs: 102_000, deadlineEpochMs: 112_000 }),
      100_000,
    )
    // A late duplicate, received three seconds on, carries an older server time.
    const after = push(live, snapshot({ version: 8, serverTimeEpochMs: 101_000 }), 103_000)
    expect(after.clockSkewMs).toBe(2_000)
    expect(remainingMs(after, 103_000)).toBe(7_000)
  })

  it('counts down correctly when the local clock runs ahead of the server', () => {
    // Local clock is 3 s fast; the deadline is 10 s after the server's "now".
    const state = push(
      initialRoomState,
      snapshot({ serverTimeEpochMs: 100_000, deadlineEpochMs: 110_000 }),
      103_000,
    )
    expect(state.clockSkewMs).toBe(-3_000)
    expect(remainingMs(state, 103_000)).toBe(10_000)
    expect(remainingMs(state, 112_000)).toBe(1_000)
  })
})
