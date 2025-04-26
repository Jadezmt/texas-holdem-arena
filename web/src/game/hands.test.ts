import { describe, expect, it } from 'vitest'
import type { HandRank } from '../types'
import { cardId } from './cards'
import { HAND_RANKS, handRankLabel, handRankStrength } from './hands'

const ALL: HandRank[] = [
  'HIGH_CARD',
  'PAIR',
  'TWO_PAIR',
  'THREE_OF_A_KIND',
  'STRAIGHT',
  'FLUSH',
  'FULL_HOUSE',
  'FOUR_OF_A_KIND',
  'STRAIGHT_FLUSH',
  'ROYAL_FLUSH',
]

describe('hand ranks', () => {
  it('names all ten categories', () => {
    expect(HAND_RANKS).toHaveLength(10)
    expect(handRankLabel('ROYAL_FLUSH')).toBe('Royal flush')
    expect(handRankLabel('FULL_HOUSE')).toBe('Full house')
    expect(handRankLabel('TWO_PAIR')).toBe('Two pair')
    expect(handRankLabel('HIGH_CARD')).toBe('High card')
    for (const rank of ALL) {
      expect(handRankLabel(rank)).not.toBe(rank)
    }
  })

  it('lists them strongest first, in standard poker order', () => {
    expect(HAND_RANKS.map((info) => info.rank)).toEqual([...ALL].reverse())
  })

  it('ranks a flush above a straight and a full house above both', () => {
    expect(handRankStrength('FLUSH')).toBeGreaterThan(handRankStrength('STRAIGHT'))
    expect(handRankStrength('FULL_HOUSE')).toBeGreaterThan(handRankStrength('FLUSH'))
    expect(handRankStrength('HIGH_CARD')).toBe(0)
    expect(handRankStrength('ROYAL_FLUSH')).toBe(9)
  })

  it('illustrates each category with five different cards', () => {
    for (const info of HAND_RANKS) {
      expect(info.example).toHaveLength(5)
      expect(new Set(info.example.map(cardId)).size).toBe(5)
    }
  })
})
