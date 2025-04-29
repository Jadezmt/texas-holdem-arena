import { useEffect, useRef } from 'react'
import type { RoomSnapshot } from '../types'
import { playCues } from './audio'
import { cuesFor } from './cues'

/** How long before the deadline the viewer's own clock starts ticking. */
const TICK_FROM_MS = 5_000

/**
 * Plays the table's sounds as snapshots arrive, and ticks through the last seconds of the
 * viewer's own turn.
 *
 * @param msLeft time left on the current deadline, already corrected for clock skew
 */
export function useTableSounds(
  room: RoomSnapshot | null,
  myPlayerId: string | null,
  msLeft: number | null,
): void {
  const previous = useRef<RoomSnapshot | null>(null)
  useEffect(() => {
    if (room === null) {
      previous.current = null
      return
    }
    playCues(cuesFor(previous.current, room, myPlayerId))
    previous.current = room
  }, [room, myPlayerId])

  const myTurn = room?.status === 'PLAYING' && room.turn !== null && room.turn.playerId === myPlayerId
  const secondsLeft = myTurn && msLeft !== null && msLeft <= TICK_FROM_MS ? Math.ceil(msLeft / 1000) : null
  useEffect(() => {
    if (secondsLeft !== null && secondsLeft > 0) {
      playCues(['tick'])
    }
  }, [secondsLeft])
}
