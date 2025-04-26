import type { Card, HandRank } from '../types'

/**
 * The ten poker hand categories. The client never ranks hands itself - the server evaluates
 * every hand and sends the category - so this is only for naming them and for the rules.
 */
export interface HandRankInfo {
  rank: HandRank
  label: string
  /** One line for the rules chart. */
  description: string
  /** Five cards that make the hand, for the rules chart. */
  example: Card[]
}

const c = (rank: Card['rank'], suit: Card['suit']): Card => ({ rank, suit })

/** Strongest first, the order a rules chart is read in. */
export const HAND_RANKS: readonly HandRankInfo[] = [
  {
    rank: 'ROYAL_FLUSH',
    label: 'Royal flush',
    description: 'Ten to ace, all one suit.',
    example: [c('ACE', 'SPADES'), c('KING', 'SPADES'), c('QUEEN', 'SPADES'), c('JACK', 'SPADES'), c('TEN', 'SPADES')],
  },
  {
    rank: 'STRAIGHT_FLUSH',
    label: 'Straight flush',
    description: 'Five in a row, all one suit.',
    example: [c('NINE', 'HEARTS'), c('EIGHT', 'HEARTS'), c('SEVEN', 'HEARTS'), c('SIX', 'HEARTS'), c('FIVE', 'HEARTS')],
  },
  {
    rank: 'FOUR_OF_A_KIND',
    label: 'Four of a kind',
    description: 'Four cards of the same rank.',
    example: [c('QUEEN', 'SPADES'), c('QUEEN', 'HEARTS'), c('QUEEN', 'DIAMONDS'), c('QUEEN', 'CLUBS'), c('FOUR', 'SPADES')],
  },
  {
    rank: 'FULL_HOUSE',
    label: 'Full house',
    description: 'Three of one rank and a pair of another.',
    example: [c('JACK', 'SPADES'), c('JACK', 'HEARTS'), c('JACK', 'CLUBS'), c('EIGHT', 'DIAMONDS'), c('EIGHT', 'CLUBS')],
  },
  {
    rank: 'FLUSH',
    label: 'Flush',
    description: 'Five cards of one suit.',
    example: [c('ACE', 'DIAMONDS'), c('JACK', 'DIAMONDS'), c('NINE', 'DIAMONDS'), c('SIX', 'DIAMONDS'), c('THREE', 'DIAMONDS')],
  },
  {
    rank: 'STRAIGHT',
    label: 'Straight',
    description: 'Five in a row. The ace plays high or low.',
    example: [c('EIGHT', 'CLUBS'), c('SEVEN', 'HEARTS'), c('SIX', 'SPADES'), c('FIVE', 'DIAMONDS'), c('FOUR', 'CLUBS')],
  },
  {
    rank: 'THREE_OF_A_KIND',
    label: 'Three of a kind',
    description: 'Three cards of the same rank.',
    example: [c('SEVEN', 'SPADES'), c('SEVEN', 'HEARTS'), c('SEVEN', 'CLUBS'), c('KING', 'DIAMONDS'), c('TWO', 'CLUBS')],
  },
  {
    rank: 'TWO_PAIR',
    label: 'Two pair',
    description: 'Two different pairs.',
    example: [c('KING', 'SPADES'), c('KING', 'HEARTS'), c('FIVE', 'CLUBS'), c('FIVE', 'DIAMONDS'), c('NINE', 'SPADES')],
  },
  {
    rank: 'PAIR',
    label: 'Pair',
    description: 'Two cards of the same rank.',
    example: [c('TEN', 'HEARTS'), c('TEN', 'CLUBS'), c('ACE', 'SPADES'), c('EIGHT', 'DIAMONDS'), c('THREE', 'HEARTS')],
  },
  {
    rank: 'HIGH_CARD',
    label: 'High card',
    description: 'None of the above: the highest card plays.',
    example: [c('ACE', 'CLUBS'), c('JACK', 'HEARTS'), c('EIGHT', 'SPADES'), c('FIVE', 'DIAMONDS'), c('TWO', 'HEARTS')],
  },
]

const BY_RANK = new Map(HAND_RANKS.map((info) => [info.rank, info]))

export function handRankLabel(rank: HandRank): string {
  return BY_RANK.get(rank)?.label ?? rank
}

/** 0 for a high card up to 9 for a royal flush. */
export function handRankStrength(rank: HandRank): number {
  return HAND_RANKS.length - 1 - HAND_RANKS.findIndex((info) => info.rank === rank)
}
