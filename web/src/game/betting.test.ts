import { describe, expect, it } from 'vitest'
import type { TurnOptions } from '../types'
import {
  actionLabel,
  actionTone,
  callLabel,
  callRequest,
  clampRaise,
  foldRequest,
  isAllInCall,
  isAllInRaise,
  onlyAllInLeft,
  potRaiseTo,
  quickSizes,
  raiseLabel,
  raiseRequest,
  streetLabel,
} from './betting'

function turn(overrides: Partial<TurnOptions> = {}): TurnOptions {
  return {
    actionId: 7,
    playerId: 'u1',
    toCall: 20,
    canRaise: true,
    minRaiseTo: 40,
    maxRaiseTo: 500,
    ...overrides,
  }
}

describe('clampRaise', () => {
  it('keeps an amount inside the legal range', () => {
    expect(clampRaise(120, turn())).toBe(120)
    expect(clampRaise(10, turn())).toBe(40)
    expect(clampRaise(9999, turn())).toBe(500)
  })

  it('rounds to whole chips and falls back to the minimum for nonsense', () => {
    expect(clampRaise(60.6, turn())).toBe(61)
    expect(clampRaise(Number.NaN, turn())).toBe(40)
    expect(clampRaise(Number.POSITIVE_INFINITY, turn())).toBe(40)
  })
})

describe('potRaiseTo', () => {
  it('is a plain fraction of the pot when there is nothing to call', () => {
    expect(potRaiseTo(1, { pot: 60, currentBet: 0, myBet: 0 })).toBe(60)
    expect(potRaiseTo(0.5, { pot: 60, currentBet: 0, myBet: 0 })).toBe(30)
  })

  it('calls first, then raises by the pot as it stands after the call', () => {
    // Blinds 5/10, first to act: pot 15, 10 to call. Pot raise = 10 + (15 + 10) = 35.
    expect(potRaiseTo(1, { pot: 15, currentBet: 10, myBet: 0 })).toBe(35)
    // Pot 100 including a bet of 40 in front of us; we have 10 in already.
    // Call 30 makes the pot 130, so the raise is to 40 + 130 = 170.
    expect(potRaiseTo(1, { pot: 100, currentBet: 40, myBet: 10 })).toBe(170)
    expect(potRaiseTo(0.5, { pot: 100, currentBet: 40, myBet: 10 })).toBe(105)
  })

  it("counts the big blind's own chips as already in", () => {
    // Heads-up, the small blind completed: pot 20, big blind has 10 in and owes nothing.
    expect(potRaiseTo(1, { pot: 20, currentBet: 10, myBet: 10 })).toBe(30)
  })
})

describe('all-in detection', () => {
  it('treats the top of the range as all-in', () => {
    expect(isAllInRaise(500, turn())).toBe(true)
    expect(isAllInRaise(499, turn())).toBe(false)
  })

  it('knows when a call takes the last chips', () => {
    expect(isAllInCall(turn({ toCall: 80 }), 80)).toBe(true)
    expect(isAllInCall(turn({ toCall: 80 }), 300)).toBe(false)
    expect(isAllInCall(turn({ toCall: 0 }), 0)).toBe(false)
  })

  it('knows when the only raise left is a shove', () => {
    expect(onlyAllInLeft(turn({ minRaiseTo: 500, maxRaiseTo: 500 }))).toBe(true)
    expect(onlyAllInLeft(turn())).toBe(false)
  })
})

describe('quickSizes', () => {
  it('offers min, half pot, pot and all-in as raise-to totals', () => {
    const sizes = quickSizes(turn(), { pot: 100, currentBet: 40, myBet: 10 })
    expect(sizes.map((size) => [size.key, size.amount])).toEqual([
      ['min', 40],
      ['half', 105],
      ['pot', 170],
      ['allin', 500],
    ])
  })

  it('clamps sizes that fall outside the legal range', () => {
    // Half the pot would be below the minimum raise; the pot is more than the stack.
    const sizes = quickSizes(turn({ minRaiseTo: 80, maxRaiseTo: 150 }), {
      pot: 100,
      currentBet: 40,
      myBet: 0,
    })
    for (const size of sizes) {
      expect(size.amount).toBeGreaterThanOrEqual(80)
      expect(size.amount).toBeLessThanOrEqual(150)
    }
    expect(sizes.at(-1)).toEqual({ key: 'allin', label: 'All-in', amount: 150 })
  })

  it('drops duplicates, keeping the all-in name for the top of the range', () => {
    const sizes = quickSizes(turn({ minRaiseTo: 120, maxRaiseTo: 120 }), {
      pot: 300,
      currentBet: 60,
      myBet: 0,
    })
    expect(sizes).toEqual([{ key: 'allin', label: 'All-in', amount: 120 }])
  })

  it('never offers the same amount twice', () => {
    const sizes = quickSizes(turn({ minRaiseTo: 20, maxRaiseTo: 1000 }), {
      pot: 15,
      currentBet: 10,
      myBet: 0,
    })
    const amounts = sizes.map((size) => size.amount)
    expect(new Set(amounts).size).toBe(amounts.length)
  })
})

describe('button labels', () => {
  it('says bet when opening and raise when facing a bet', () => {
    expect(raiseLabel(40, turn({ toCall: 0 }), 0)).toBe('Bet 40')
    expect(raiseLabel(120, turn(), 40)).toBe('Raise to 120')
  })

  it('says all-in at the top of the range, with thousands separators', () => {
    expect(raiseLabel(1500, turn({ maxRaiseTo: 1500 }), 40)).toBe('All-in 1,500')
  })

  it('offers a check when nothing is owed, otherwise the call amount', () => {
    expect(callLabel(turn({ toCall: 0 }), 300)).toBe('Check')
    expect(callLabel(turn({ toCall: 20 }), 300)).toBe('Call 20')
    expect(callLabel(turn({ toCall: 80 }), 80)).toBe('Call 80 (all-in)')
  })
})

describe('action requests', () => {
  it('echo the action id the server asked the question with', () => {
    expect(foldRequest(turn())).toEqual({ actionId: 7, type: 'FOLD' })
    expect(callRequest(turn())).toEqual({ actionId: 7, type: 'CALL' })
    expect(callRequest(turn({ toCall: 0 }))).toEqual({ actionId: 7, type: 'CHECK' })
  })

  it('never send a raise outside the legal range', () => {
    expect(raiseRequest(turn(), 120)).toEqual({ actionId: 7, type: 'RAISE', amount: 120 })
    expect(raiseRequest(turn(), 5)).toEqual({ actionId: 7, type: 'RAISE', amount: 40 })
    expect(raiseRequest(turn(), 100_000)).toEqual({ actionId: 7, type: 'RAISE', amount: 500 })
  })
})

describe('seat action labels', () => {
  it('describes each action the way it is said at a table', () => {
    expect(actionLabel({ type: 'SMALL_BLIND', amount: 5 })).toBe('Small blind 5')
    expect(actionLabel({ type: 'BIG_BLIND', amount: 10 })).toBe('Big blind 10')
    expect(actionLabel({ type: 'FOLD', amount: 0 })).toBe('Fold')
    expect(actionLabel({ type: 'CHECK', amount: 0 })).toBe('Check')
    expect(actionLabel({ type: 'CALL', amount: 20 })).toBe('Call 20')
    expect(actionLabel({ type: 'BET', amount: 40 })).toBe('Bet 40')
    expect(actionLabel({ type: 'RAISE', amount: 60 })).toBe('Raise to 60')
    expect(actionLabel({ type: 'ALL_IN', amount: 1250 })).toBe('All-in 1,250')
  })

  it('groups actions by tone', () => {
    expect(actionTone({ type: 'RAISE', amount: 60 })).toBe('raise')
    expect(actionTone({ type: 'ALL_IN', amount: 60 })).toBe('raise')
    expect(actionTone({ type: 'CALL', amount: 20 })).toBe('call')
    expect(actionTone({ type: 'CHECK', amount: 0 })).toBe('call')
    expect(actionTone({ type: 'FOLD', amount: 0 })).toBe('fold')
    expect(actionTone({ type: 'BIG_BLIND', amount: 10 })).toBe('blind')
  })

  it('names the streets', () => {
    expect(streetLabel('PREFLOP')).toBe('Pre-flop')
    expect(streetLabel('RIVER')).toBe('River')
  })
})

describe('awkward amounts', () => {
  it('rounds half of an odd pot to a whole chip', () => {
    // Half of 15 is 7.5: there are no half chips, so the bet is 8.
    expect(potRaiseTo(0.5, { pot: 15, currentBet: 0, myBet: 0 })).toBe(8)
  })

  it('leaves one legal amount when the minimum raise is the whole stack', () => {
    const shove = turn({ minRaiseTo: 180, maxRaiseTo: 180 })
    expect(clampRaise(40, shove)).toBe(180)
    expect(clampRaise(1000, shove)).toBe(180)
    expect(raiseRequest(shove, 60)).toEqual({ actionId: 7, type: 'RAISE', amount: 180 })
    expect(raiseLabel(180, shove, 60)).toBe('All-in 180')
  })

  it('calls a pot-sized raise all-in when the stack cannot cover it', () => {
    // Facing 20 into 50: half pot is 55 and a pot raise would be 90, but only 80 is behind.
    const sizes = quickSizes(turn({ minRaiseTo: 40, maxRaiseTo: 80 }), { pot: 50, currentBet: 20, myBet: 0 })
    expect(sizes.map((size) => [size.key, size.amount])).toEqual([
      ['min', 40],
      ['half', 55],
      ['allin', 80],
    ])
  })
})
