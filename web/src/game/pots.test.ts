import { describe, expect, it } from 'vitest'
import type { HandEntry, HandResult } from '../types'
import { joinNames, potName, wasUncontested } from './pots'

function entry(overrides: Partial<HandEntry>): HandEntry {
  return {
    playerId: 'u1',
    name: 'jade',
    bot: false,
    folded: false,
    shown: false,
    cards: null,
    handRank: null,
    bestCards: null,
    winner: false,
    won: 0,
    chips: 0,
    ...overrides,
  }
}

function result(entries: HandEntry[]): HandResult {
  return { handNumber: 1, board: [], pot: 30, pots: [{ amount: 30, winnerIds: ['u1'] }], entries }
}

describe('potName', () => {
  it('calls a lone pot just the pot', () => {
    expect(potName(0, 1)).toBe('Pot')
  })

  it('names the main pot and numbers side pots only when there are several', () => {
    expect(potName(0, 2)).toBe('Main pot')
    expect(potName(1, 2)).toBe('Side pot')
    expect(potName(1, 3)).toBe('Side pot 1')
    expect(potName(2, 3)).toBe('Side pot 2')
  })
})

describe('wasUncontested', () => {
  it('is true when the winner took the pot without showing', () => {
    expect(
      wasUncontested(
        result([entry({ winner: true, won: 30, chips: 20 }), entry({ playerId: 'b1', folded: true })]),
      ),
    ).toBe(true)
  })

  it('is false once any hand was shown down', () => {
    expect(
      wasUncontested(
        result([
          entry({ winner: true, shown: true, handRank: 'PAIR' }),
          entry({ playerId: 'b1', shown: true, handRank: 'HIGH_CARD' }),
        ]),
      ),
    ).toBe(false)
  })
})

describe('joinNames', () => {
  it('reads naturally for one, two and many names', () => {
    expect(joinNames(['jade'])).toBe('jade')
    expect(joinNames(['jade', 'Ada'])).toBe('jade and Ada')
    expect(joinNames(['jade', 'Ada', 'river'])).toBe('jade, Ada and river')
    expect(joinNames([])).toBe('nobody')
  })
})
