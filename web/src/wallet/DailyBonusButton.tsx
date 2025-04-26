import { formatChips } from '../format'
import { DAILY_BONUS } from '../game/stakes'
import type { Wallet } from '../types'

/** Offers the once-a-day bonus, or says when it has already been taken. */
export function DailyBonusButton({
  wallet,
  claiming,
  onClaim,
}: {
  wallet: Wallet | null
  claiming: boolean
  onClaim: () => void
}) {
  if (wallet === null) {
    return null
  }
  if (!wallet.dailyBonusAvailable) {
    return <p className="muted small bonus-claimed">Daily bonus claimed. Come back tomorrow.</p>
  }
  return (
    <button type="button" className="btn btn-primary bonus-button" disabled={claiming} onClick={onClaim}>
      {claiming ? 'Claiming…' : `Claim daily bonus (+${formatChips(DAILY_BONUS)})`}
    </button>
  )
}
