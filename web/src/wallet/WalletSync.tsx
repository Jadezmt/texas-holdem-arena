import { useAuth } from '../auth/authContext'
import { useSubscription } from '../realtime/realtimeContext'
import type { WalletUpdate } from '../types'

/**
 * Keeps the chip balance shown across the app live. The server pushes the new balance on
 * the player's private queue whenever chips move: a buy-in when a match starts, a payout
 * when it ends.
 */
export function WalletSync() {
  const { setChips } = useAuth()
  useSubscription<WalletUpdate>('/user/queue/wallet', (update) => setChips(update.balance))
  return null
}
