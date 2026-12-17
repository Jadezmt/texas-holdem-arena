import type { HandResult } from '../types'

/** How a pot is named: the first is the main pot, the rest are numbered side pots. */
export function potName(index: number, count: number): string {
  if (index === 0) {
    return count === 1 ? 'Pot' : 'Main pot'
  }
  return count === 2 ? 'Side pot' : `Side pot ${index}`
}

/** True when the hand ended because everyone else folded: no cards were shown. */
export function wasUncontested(result: HandResult): boolean {
  return result.entries.every((entry) => !entry.shown)
}

/** "jade", "jade and Ada", "jade, Ada and river". */
export function joinNames(names: readonly string[]): string {
  if (names.length <= 1) {
    return names[0] ?? 'nobody'
  }
  return `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`
}
