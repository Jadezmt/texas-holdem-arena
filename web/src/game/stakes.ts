import type { ChipTransaction } from '../types'

/**
 * Client-side copy of the table-stakes arithmetic. The server computes the real amounts and
 * sends them with every room snapshot; these only let the create-table form show a buy-in
 * before a room exists.
 */

/** Big blinds a table can be created with. The small blind is always half. */
export const BIG_BLIND_OPTIONS: readonly number[] = [4, 10, 20, 50, 100]

export const DEFAULT_BIG_BLIND = 10

/** Match lengths, in hands, offered when creating a table. */
export const HAND_OPTIONS: readonly number[] = [5, 10, 15, 20]

export const DEFAULT_HANDS = 10

/** Every seat buys in for, and starts with, this many big blinds. */
export const BUY_IN_BIG_BLINDS = 50

/** Chips added by the once-a-day bonus. */
export const DAILY_BONUS = 200

export function smallBlindFor(bigBlind: number): number {
  return bigBlind / 2
}

/** Stakes the way players say them: "5/10". */
export function blindsLabel(bigBlind: number): string {
  return `${smallBlindFor(bigBlind)}/${bigBlind}`
}

/** Chips held from each player for a whole match; it is also their starting stack. */
export function buyInFor(bigBlind: number): number {
  return bigBlind * BUY_IN_BIG_BLINDS
}

export function canAfford(balance: number, buyIn: number): boolean {
  return balance >= buyIn
}

/** How many more chips are needed to cover a buy-in; 0 when the balance is enough. */
export function shortfall(balance: number, buyIn: number): number {
  return Math.max(0, buyIn - balance)
}

/** What a wallet transaction was, in words a player would use. */
export function transactionLabel(transaction: Pick<ChipTransaction, 'type' | 'memo'>): string {
  switch (transaction.type) {
    case 'SIGNUP_BONUS':
      return 'Sign-up bonus'
    case 'DAILY_BONUS':
      return 'Daily bonus'
    case 'BUY_IN':
      return 'Buy-in'
    case 'PAYOUT':
      return transaction.memo === 'refund' ? 'Refund' : 'Payout'
  }
}
