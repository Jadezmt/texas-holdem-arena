import { describe, expect, it } from 'vitest'
import type { HandRank } from '../types'
import { cardId } from './cards'
import type { Card } from '../types'
import { HAND_RANKS, describeHand, handRankLabel, handRankStrength } from './hands'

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

describe('describing a hand in words', () => {
  const cards = (...ranks: Card['rank'][]): Card[] => ranks.map((rank) => ({ rank, suit: 'SPADES' }))

  it.each([
    ['HIGH_CARD', cards('ACE'), 'Ace high'],
    ['HIGH_CARD', cards('KING', 'JACK', 'NINE', 'FOUR', 'TWO'), 'King high'],
    ['PAIR', cards('KING', 'KING'), 'Pair of Kings'],
    ['PAIR', cards('SIX', 'SIX', 'ACE', 'TEN', 'FOUR'), 'Pair of Sixes'],
    ['TWO_PAIR', cards('JACK', 'JACK', 'TEN', 'TEN', 'QUEEN'), 'Two pair, Jacks and Tens'],
    ['THREE_OF_A_KIND', cards('TWO', 'TWO', 'TWO', 'ACE', 'KING'), 'Three Twos'],
    ['STRAIGHT', cards('FIVE', 'FOUR', 'THREE', 'TWO', 'ACE'), 'Straight, Five high'],
    ['FLUSH', cards('ACE', 'JACK', 'NINE', 'FOUR', 'TWO'), 'Flush, Ace high'],
    ['FULL_HOUSE', cards('TEN', 'TEN', 'TEN', 'FOUR', 'FOUR'), 'Full house, Tens over Fours'],
    ['FOUR_OF_A_KIND', cards('NINE', 'NINE', 'NINE', 'NINE', 'ACE'), 'Four Nines'],
    ['STRAIGHT_FLUSH', cards('NINE', 'EIGHT', 'SEVEN', 'SIX', 'FIVE'), 'Straight flush, Nine high'],
    ['ROYAL_FLUSH', cards('ACE', 'KING', 'QUEEN', 'JACK', 'TEN'), 'Royal flush'],
  ] as const)('%s reads as "%s"', (rank, best, expected) => {
    expect(describeHand(rank, best)).toBe(expected)
  })

  it('falls back to the category name when the cards are unknown', () => {
    expect(describeHand('TWO_PAIR', null)).toBe('Two pair')
    expect(describeHand('FULL_HOUSE', [])).toBe('Full house')
  })
})
