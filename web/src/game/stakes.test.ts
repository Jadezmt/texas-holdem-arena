import { describe, expect, it } from 'vitest'
import {
  BIG_BLIND_OPTIONS,
  BUY_IN_BIG_BLINDS,
  DEFAULT_BIG_BLIND,
  DEFAULT_HANDS,
  HAND_OPTIONS,
  blindsLabel,
  buyInFor,
  canAfford,
  shortfall,
  smallBlindFor,
  transactionLabel,
} from './stakes'

describe('table stakes', () => {
  it('offers the defaults among the options', () => {
    expect(BIG_BLIND_OPTIONS).toContain(DEFAULT_BIG_BLIND)
    expect(HAND_OPTIONS).toContain(DEFAULT_HANDS)
  })

  it('only offers even big blinds, so the small blind is a whole number of chips', () => {
    for (const bigBlind of BIG_BLIND_OPTIONS) {
      expect(bigBlind % 2).toBe(0)
      expect(Number.isInteger(smallBlindFor(bigBlind))).toBe(true)
    }
  })

  it('makes the small blind half the big blind', () => {
    expect(smallBlindFor(10)).toBe(5)
    expect(smallBlindFor(4)).toBe(2)
    expect(smallBlindFor(100)).toBe(50)
  })

  it('writes blinds the way players say them', () => {
    expect(blindsLabel(4)).toBe('2/4')
    expect(blindsLabel(10)).toBe('5/10')
    expect(blindsLabel(100)).toBe('50/100')
  })

  it('sets the buy-in at fifty big blinds', () => {
    expect(BUY_IN_BIG_BLINDS).toBe(50)
    expect(buyInFor(4)).toBe(200)
    expect(buyInFor(10)).toBe(500)
    expect(buyInFor(20)).toBe(1000)
    expect(buyInFor(100)).toBe(5000)
  })

  it('lets a new player, with 1,000 chips, afford the default table', () => {
    expect(canAfford(1000, buyInFor(DEFAULT_BIG_BLIND))).toBe(true)
  })

  it('lets a player in only when the balance covers the buy-in', () => {
    expect(canAfford(500, 500)).toBe(true)
    expect(canAfford(499, 500)).toBe(false)
    expect(canAfford(1000, 500)).toBe(true)
  })

  it('reports how many chips are missing, never a negative number', () => {
    expect(shortfall(40, 500)).toBe(460)
    expect(shortfall(500, 500)).toBe(0)
    expect(shortfall(900, 500)).toBe(0)
  })
})

describe('transactionLabel', () => {
  it('names each kind of wallet movement', () => {
    expect(transactionLabel({ type: 'SIGNUP_BONUS', memo: null })).toBe('Sign-up bonus')
    expect(transactionLabel({ type: 'DAILY_BONUS', memo: null })).toBe('Daily bonus')
    expect(transactionLabel({ type: 'BUY_IN', memo: null })).toBe('Buy-in')
    expect(transactionLabel({ type: 'PAYOUT', memo: null })).toBe('Payout')
  })

  it('calls a payout that returns an unplayed buy-in a refund', () => {
    expect(transactionLabel({ type: 'PAYOUT', memo: 'refund' })).toBe('Refund')
    expect(transactionLabel({ type: 'PAYOUT', memo: 'something else' })).toBe('Payout')
  })
})
