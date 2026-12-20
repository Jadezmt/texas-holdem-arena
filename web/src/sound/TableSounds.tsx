import { useNow } from '../hooks'
import { remainingMs, type RoomState } from '../state/roomState'
import { useTableSounds } from './useTableSounds'

/**
 * Renders nothing; listens to the room and plays its sounds. A component of its own so the
 * clock it reads for the last-seconds tick does not re-render the whole table.
 */
export function TableSounds({ state, myPlayerId }: { state: RoomState; myPlayerId: string | null }) {
  const now = useNow(250)
  useTableSounds(state.room, myPlayerId, remainingMs(state, now))
  return null
}
