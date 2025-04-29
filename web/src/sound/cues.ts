import type { ActionType, RoomSnapshot } from '../types'

/** Everything the table can sound like. Each cue is synthesised in `audio.ts`. */
export type SoundCue =
  | 'deal' // hole cards going round the table
  | 'flop' // three board cards
  | 'card' // one board card
  | 'check' // a knock on the felt
  | 'chips' // a bet, call or raise
  | 'allIn' // a whole stack going in
  | 'fold' // cards sliding into the muck
  | 'turn' // it is the viewer's turn
  | 'win' // the viewer takes the pot
  | 'pot' // someone else takes the pot
  | 'tick' // the viewer's clock is running out

const ACTION_CUES: Partial<Record<ActionType, SoundCue>> = {
  FOLD: 'fold',
  CHECK: 'check',
  CALL: 'chips',
  BET: 'chips',
  RAISE: 'chips',
  ALL_IN: 'allIn',
}

/** Loudest first: when two seats change in one snapshot only the bigger event is heard. */
const ACTION_PRIORITY: readonly SoundCue[] = ['allIn', 'chips', 'check', 'fold']

/**
 * What should be heard when the table moves from `prev` to `next`, in playing order.
 *
 * Sounds are derived from snapshots rather than sent by the server, so a client that
 * misses a message simply misses a sound, and a page that has just loaded (no `prev`)
 * stays quiet instead of replaying the hand so far.
 */
export function cuesFor(
  prev: RoomSnapshot | null,
  next: RoomSnapshot,
  myPlayerId: string | null,
): SoundCue[] {
  if (prev === null || prev.code !== next.code || next.version <= prev.version) {
    return []
  }
  const cues: SoundCue[] = []
  const sameHand = prev.status === 'PLAYING' && prev.handNumber === next.handNumber

  if (next.status === 'PLAYING' && !sameHand) {
    // A new hand: the blinds go in with the deal, so they get no sound of their own.
    cues.push('deal')
  } else if (next.status === 'PLAYING') {
    const action = loudestAction(prev, next)
    const boardGrew = next.board.length > prev.board.length
    if (action !== null) {
      cues.push(action)
    } else if (boardGrew && prev.turn !== null) {
      // The action that closed the street is wiped by the new street's snapshot; the pot
      // says whether it put chips in.
      cues.push(next.pot > prev.pot ? 'chips' : 'check')
    }
    if (boardGrew) {
      cues.push(next.board.length - prev.board.length >= 3 ? 'flop' : 'card')
    }
  } else if (next.status === 'SHOWDOWN' && prev.status === 'PLAYING') {
    const mine = next.showdown?.entries.find((entry) => entry.playerId === myPlayerId)
    cues.push(mine?.winner === true ? 'win' : 'pot')
  }

  const turn = next.turn
  if (
    next.status === 'PLAYING' &&
    turn !== null &&
    turn.playerId === myPlayerId &&
    prev.turn?.actionId !== turn.actionId
  ) {
    cues.push('turn')
  }
  return cues
}

/** The most notable action taken between two snapshots of the same hand, if any. */
function loudestAction(prev: RoomSnapshot, next: RoomSnapshot): SoundCue | null {
  let best: SoundCue | null = null
  for (const player of next.players) {
    const now = player.lastAction
    if (now === null) {
      continue
    }
    const before = prev.players.find((other) => other.playerId === player.playerId)?.lastAction
    if (before !== null && before !== undefined && before.type === now.type && before.amount === now.amount) {
      continue
    }
    const cue = ACTION_CUES[now.type]
    if (cue !== undefined && (best === null || ACTION_PRIORITY.indexOf(cue) < ACTION_PRIORITY.indexOf(best))) {
      best = cue
    }
  }
  return best
}
