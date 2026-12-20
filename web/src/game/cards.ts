import type { Card, Rank, Suit } from '../types'

interface RankInfo {
  value: number
  symbol: string
  name: string
}

const RANKS: Record<Rank, RankInfo> = {
  TWO: { value: 2, symbol: '2', name: 'Two' },
  THREE: { value: 3, symbol: '3', name: 'Three' },
  FOUR: { value: 4, symbol: '4', name: 'Four' },
  FIVE: { value: 5, symbol: '5', name: 'Five' },
  SIX: { value: 6, symbol: '6', name: 'Six' },
  SEVEN: { value: 7, symbol: '7', name: 'Seven' },
  EIGHT: { value: 8, symbol: '8', name: 'Eight' },
  NINE: { value: 9, symbol: '9', name: 'Nine' },
  TEN: { value: 10, symbol: '10', name: 'Ten' },
  JACK: { value: 11, symbol: 'J', name: 'Jack' },
  QUEEN: { value: 12, symbol: 'Q', name: 'Queen' },
  KING: { value: 13, symbol: 'K', name: 'King' },
  ACE: { value: 14, symbol: 'A', name: 'Ace' },
}

const SUIT_NAMES: Record<Suit, string> = {
  CLUBS: 'clubs',
  DIAMONDS: 'diamonds',
  HEARTS: 'hearts',
  SPADES: 'spades',
}

/** Numeric strength of a rank: 2 for a two up to 14 for an ace. */
export function rankValue(rank: Rank): number {
  return RANKS[rank].value
}

/** A rank in words, e.g. "King". */
export function rankName(rank: Rank): string {
  return RANKS[rank].name
}

/** A rank in words for more than one card, e.g. "Kings", "Sixes". */
export function rankNamePlural(rank: Rank): string {
  const name = RANKS[rank].name
  return name.endsWith('x') ? `${name}es` : `${name}s`
}

/** Stable identity for a card, usable as a React key or a set member. */
export function cardId(card: Card): string {
  return `${card.rank}:${card.suit}`
}

export function sameCard(a: Card, b: Card): boolean {
  return a.rank === b.rank && a.suit === b.suit
}

/** Spoken name of a card, e.g. "Ace of spades". Used as image alt text. */
export function cardName(card: Card): string {
  return `${RANKS[card.rank].name} of ${SUIT_NAMES[card.suit]}`
}

/** Path of the card's face image under /public. */
export function cardImage(card: Card): string {
  return `/cards/${RANKS[card.rank].symbol}_of_${SUIT_NAMES[card.suit]}.png`
}

/** Whether `card` is one of `cards`. */
export function includesCard(cards: readonly Card[] | null | undefined, card: Card): boolean {
  return cards !== null && cards !== undefined && cards.some((other) => sameCard(other, card))
}

/**
 * The seat id the server gives a registered user ("u" + user id). Stored hand logs carry
 * only seat ids, so this is how a player's own rows are recognised in match history.
 */
export function playerIdOfUser(userId: number): string {
  return `u${userId}`
}
