import { formatChips } from '../format'
import type { ActionRequest, SeatAction, Street, TurnOptions } from '../types'

/**
 * Bet sizing for the action bar. Every amount here is a "raise to": the total a seat will
 * have in front of it on this street, which is what the server expects. The server remains
 * the judge of what is legal; these only keep the controls inside the limits it published.
 */

/** The betting situation the acting seat faces. */
export interface BetContext {
  /** Every chip in the middle, this street's bets included. */
  pot: number
  /** Highest street bet so far. */
  currentBet: number
  /** What the acting seat already has in on this street. */
  myBet: number
}

export interface QuickSize {
  key: 'min' | 'half' | 'pot' | 'allin'
  label: string
  amount: number
}

/** Forces an amount into the legal raise range, as a whole number of chips. */
export function clampRaise(amount: number, turn: TurnOptions): number {
  if (!Number.isFinite(amount)) {
    return turn.minRaiseTo
  }
  return Math.min(turn.maxRaiseTo, Math.max(turn.minRaiseTo, Math.round(amount)))
}

/**
 * The raise-to total for a bet of `fraction` of the pot. A pot-sized raise first calls, then
 * raises by what the pot holds after that call; with nothing to call it is simply a
 * pot-sized bet.
 */
export function potRaiseTo(fraction: number, context: BetContext): number {
  const toCall = Math.max(0, context.currentBet - context.myBet)
  return context.currentBet + Math.round(fraction * (context.pot + toCall))
}

/** Whether raising to `amount` commits the acting seat's whole stack. */
export function isAllInRaise(amount: number, turn: TurnOptions): boolean {
  return amount >= turn.maxRaiseTo
}

/** Whether calling takes the acting seat's last chips. */
export function isAllInCall(turn: TurnOptions, stack: number): boolean {
  return turn.toCall > 0 && turn.toCall >= stack
}

/** True when the only raise left is all-in, so there is nothing to size. */
export function onlyAllInLeft(turn: TurnOptions): boolean {
  return turn.minRaiseTo >= turn.maxRaiseTo
}

/**
 * Shortcut sizes, each clamped to the legal range. Sizes that clamp to the same amount as
 * an earlier one are dropped, so a short stack is not offered four ways to move all-in.
 */
export function quickSizes(turn: TurnOptions, context: BetContext): QuickSize[] {
  const candidates: QuickSize[] = [
    { key: 'min', label: 'Min', amount: turn.minRaiseTo },
    { key: 'half', label: '½ pot', amount: clampRaise(potRaiseTo(0.5, context), turn) },
    { key: 'pot', label: 'Pot', amount: clampRaise(potRaiseTo(1, context), turn) },
    { key: 'allin', label: 'All-in', amount: turn.maxRaiseTo },
  ]
  const sizes: QuickSize[] = []
  for (const candidate of candidates) {
    const duplicate = sizes.findIndex((size) => size.amount === candidate.amount)
    if (duplicate === -1) {
      sizes.push(candidate)
    } else if (candidate.key === 'allin') {
      // All-in is the clearest name for the top of the range.
      sizes[duplicate] = candidate
    }
  }
  return sizes
}

/** The label of the raise button: "Bet 40", "Raise to 120" or "All-in 500". */
export function raiseLabel(amount: number, turn: TurnOptions, currentBet: number): string {
  if (isAllInRaise(amount, turn)) {
    return `All-in ${formatChips(amount)}`
  }
  return currentBet === 0 ? `Bet ${formatChips(amount)}` : `Raise to ${formatChips(amount)}`
}

/** The label of the check/call button. */
export function callLabel(turn: TurnOptions, stack: number): string {
  if (turn.toCall === 0) {
    return 'Check'
  }
  return isAllInCall(turn, stack)
    ? `Call ${formatChips(turn.toCall)} (all-in)`
    : `Call ${formatChips(turn.toCall)}`
}

export function foldRequest(turn: TurnOptions): ActionRequest {
  return { actionId: turn.actionId, type: 'FOLD' }
}

/** A check when nothing is owed, otherwise a call. */
export function callRequest(turn: TurnOptions): ActionRequest {
  return { actionId: turn.actionId, type: turn.toCall === 0 ? 'CHECK' : 'CALL' }
}

export function raiseRequest(turn: TurnOptions, amount: number): ActionRequest {
  return { actionId: turn.actionId, type: 'RAISE', amount: clampRaise(amount, turn) }
}

/** What a seat last did, as shown beside it: "Call 20", "Raise to 60", "All-in 500". */
export function actionLabel(action: SeatAction): string {
  const amount = formatChips(action.amount)
  switch (action.type) {
    case 'SMALL_BLIND':
      return `Small blind ${amount}`
    case 'BIG_BLIND':
      return `Big blind ${amount}`
    case 'FOLD':
      return 'Fold'
    case 'CHECK':
      return 'Check'
    case 'CALL':
      return `Call ${amount}`
    case 'BET':
      return `Bet ${amount}`
    case 'RAISE':
      return `Raise to ${amount}`
    case 'ALL_IN':
      return `All-in ${amount}`
  }
}

/** Tone class for an action label: aggressive, passive or out. */
export function actionTone(action: SeatAction): 'raise' | 'call' | 'fold' | 'blind' {
  switch (action.type) {
    case 'BET':
    case 'RAISE':
    case 'ALL_IN':
      return 'raise'
    case 'FOLD':
      return 'fold'
    case 'SMALL_BLIND':
    case 'BIG_BLIND':
      return 'blind'
    default:
      return 'call'
  }
}

const STREET_LABELS: Record<Street, string> = {
  PREFLOP: 'Pre-flop',
  FLOP: 'Flop',
  TURN: 'Turn',
  RIVER: 'River',
}

export function streetLabel(street: Street): string {
  return STREET_LABELS[street]
}
