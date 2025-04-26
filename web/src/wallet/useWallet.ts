import { useEffect, useState } from 'react'
import { api, describeError } from '../api/client'
import { useAuth, useSession } from '../auth/authContext'
import { useToasts } from '../components/toastContext'
import { formatChips } from '../format'
import { DAILY_BONUS } from '../game/stakes'
import { useAction } from '../hooks'
import { useRealtime } from '../realtime/realtimeContext'
import type { Wallet } from '../types'

/**
 * The signed-in player's wallet: balance, recent transactions and whether today's bonus is
 * still unclaimed. It is re-read on arrival, after every reconnect, and whenever the server
 * pushes a new balance, so the transaction list never lags behind the number in the header.
 */
export function useWallet(): { wallet: Wallet | null; claiming: boolean; claim: () => void } {
  const { user } = useSession()
  const { setChips } = useAuth()
  const { epoch } = useRealtime()
  const { notify } = useToasts()
  const [wallet, setWallet] = useState<Wallet | null>(null)
  const { busy: claiming, run } = useAction()
  const chips = user.chips

  useEffect(() => {
    let cancelled = false
    api
      .wallet()
      .then((loaded) => {
        if (!cancelled) {
          setWallet(loaded)
          setChips(loaded.balance)
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          notify(describeError(error), 'error')
        }
      })
    return () => {
      cancelled = true
    }
  }, [epoch, chips, setChips, notify])

  function claim() {
    run(async () => {
      try {
        const updated = await api.claimDailyBonus()
        setWallet(updated)
        setChips(updated.balance)
        notify(`Daily bonus claimed: +${formatChips(DAILY_BONUS)} chips.`, 'success')
      } catch (error) {
        // Most likely already claimed (perhaps in another tab): re-read so the button goes.
        api
          .wallet()
          .then(setWallet)
          .catch(() => undefined)
        throw error
      }
    })
  }

  return { wallet, claiming, claim }
}
