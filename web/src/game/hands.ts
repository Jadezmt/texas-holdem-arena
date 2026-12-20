import type { Card, HandRank } from '../types'
import { rankName, rankNamePlural } from './cards'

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

/**
 * A hand in words, as a player would say it: "Pair of Kings", "Ace high", "Full house,
 * Tens over Fours". `bestCards` is the server's reading order - the cards that make the
 * category first, then kickers - so the names come straight from the front of it. Falls
 * back to the plain category name when the cards are not known.
 */
export function describeHand(rank: HandRank, bestCards: readonly Card[] | null): string {
  const label = handRankLabel(rank)
  const first = bestCards?.[0]
  if (first === undefined || bestCards === null) {
    return label
  }
  switch (rank) {
    case 'HIGH_CARD':
      return `${rankName(first.rank)} high`
    case 'PAIR':
      return `Pair of ${rankNamePlural(first.rank)}`
    case 'TWO_PAIR': {
      const second = bestCards[2]
      return second === undefined
        ? label
        : `Two pair, ${rankNamePlural(first.rank)} and ${rankNamePlural(second.rank)}`
    }
    case 'THREE_OF_A_KIND':
      return `Three ${rankNamePlural(first.rank)}`
    case 'STRAIGHT':
    case 'FLUSH':
    case 'STRAIGHT_FLUSH':
      return `${label}, ${rankName(first.rank)} high`
    case 'FULL_HOUSE': {
      const pair = bestCards[3]
      return pair === undefined
        ? label
        : `Full house, ${rankNamePlural(first.rank)} over ${rankNamePlural(pair.rank)}`
    }
    case 'FOUR_OF_A_KIND':
      return `Four ${rankNamePlural(first.rank)}`
    case 'ROYAL_FLUSH':
      return label
  }
}

/** 0 for a high card up to 9 for a royal flush. */
export function handRankStrength(rank: HandRank): number {
  return HAND_RANKS.length - 1 - HAND_RANKS.findIndex((info) => info.rank === rank)
}
