import type { HandView, RoomSnapshot, RoomView } from '../types'

/** Everything the client knows about the room it is looking at. */
export interface RoomState {
  room: RoomSnapshot | null
  /** The viewer's private cards, as last received. See {@link currentHand}. */
  hand: HandView | null
  /** Server clock minus local clock, measured when the latest snapshot arrived. */
  clockSkewMs: number
}

export type RoomAction =
  /** A REST read of the room: public state plus the caller's hand, taken atomically. */
  | { type: 'view'; view: RoomView; receivedAt: number }
  /** A snapshot pushed over the room topic. */
  | { type: 'snapshot'; snapshot: RoomSnapshot; receivedAt: number }
  /** The viewer's cards pushed over their private queue. */
  | { type: 'hand'; hand: HandView }
  | { type: 'reset' }

export const initialRoomState: RoomState = { room: null, hand: null, clockSkewMs: 0 }

/**
 * Whether a pushed snapshot should replace the one currently held. The server stamps every
 * change with an increasing version, so anything that is not strictly newer is a duplicate
 * or arrived out of order and is dropped.
 */
export function isNewerSnapshot(current: RoomSnapshot | null, incoming: RoomSnapshot): boolean {
  if (current === null || current.code !== incoming.code) {
    return true
  }
  return incoming.version > current.version
}

function withSnapshot(
  snapshot: RoomSnapshot,
  hand: HandView | null,
  receivedAt: number,
): RoomState {
  return {
    room: snapshot,
    // Between matches nobody holds cards; dropping them here means a hand from the last
    // match can never be mistaken for one in the next.
    hand: snapshot.status === 'WAITING' ? null : hand,
    clockSkewMs: snapshot.serverTimeEpochMs - receivedAt,
  }
}

export function roomReducer(state: RoomState, action: RoomAction): RoomState {
  switch (action.type) {
    case 'snapshot':
      if (!isNewerSnapshot(state.room, action.snapshot)) {
        return state
      }
      return withSnapshot(action.snapshot, state.hand, action.receivedAt)

    case 'view': {
      const { room, hand } = action.view
      // A read does not bump the version, so an equal version is the same state and still
      // carries the hand; only a strictly older read is stale.
      const stale =
        state.room !== null && state.room.code === room.code && room.version < state.room.version
      if (stale) {
        return state
      }
      return withSnapshot(room, hand, action.receivedAt)
    }

    case 'hand':
      if (state.room !== null && state.room.code !== action.hand.roomCode) {
        return state
      }
      return { ...state, hand: action.hand }

    case 'reset':
      return initialRoomState
  }
}

/**
 * The hole cards that belong to the hand on screen, or null. Cards for the next hand can
 * arrive just before that hand's snapshot, so the two are matched by hand number.
 */
export function currentHand(state: RoomState): HandView | null {
  const { room, hand } = state
  if (room === null || hand === null || room.status === 'WAITING') {
    return null
  }
  return hand.roomCode === room.code && hand.handNumber === room.handNumber ? hand : null
}

/** Milliseconds left on the current clock (a turn, a showdown pause, a run-out step), never negative; null when there is no deadline. */
export function remainingMs(state: RoomState, localNow: number): number | null {
  const deadline = state.room?.deadlineEpochMs
  if (deadline === null || deadline === undefined) {
    return null
  }
  return Math.max(0, deadline - (localNow + state.clockSkewMs))
}
