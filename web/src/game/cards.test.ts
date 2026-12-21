import { describe, expect, it } from 'vitest'
import type { Card, Rank, Suit } from '../types'
import {
  cardId,
  cardImage,
  cardName,
  includesCard,
  playerIdOfUser,
  rankName,
  rankNamePlural,
  rankValue,
  sameCard,
} from './cards'

const RANKS: Rank[] = [
  'TWO',
  'THREE',
  'FOUR',
  'FIVE',
  'SIX',
  'SEVEN',
  'EIGHT',
  'NINE',
  'TEN',
  'JACK',
  'QUEEN',
  'KING',
  'ACE',
]
const SUITS: Suit[] = ['CLUBS', 'DIAMONDS', 'HEARTS', 'SPADES']
const DECK: Card[] = SUITS.flatMap((suit) => RANKS.map((rank) => ({ suit, rank })))

const aceOfSpades: Card = { rank: 'ACE', suit: 'SPADES' }

describe('ranks', () => {
  it('count up from 2 for a two to 14 for an ace', () => {
    expect(RANKS.map(rankValue)).toEqual([2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14])
  })

  it('are named in words, with an English plural', () => {
    expect(rankName('KING')).toBe('King')
    expect(rankNamePlural('KING')).toBe('Kings')
    expect(rankNamePlural('TWO')).toBe('Twos')
    expect(rankNamePlural('ACE')).toBe('Aces')
    // The one rank that takes "-es".
    expect(rankNamePlural('SIX')).toBe('Sixes')
  })
})

describe('cards', () => {
  it('have an id that is unique across the deck', () => {
    expect(cardId(aceOfSpades)).toBe('ACE:SPADES')
    expect(new Set(DECK.map(cardId)).size).toBe(52)
  })

  it('are the same card only when both rank and suit match', () => {
    expect(sameCard(aceOfSpades, { rank: 'ACE', suit: 'SPADES' })).toBe(true)
    expect(sameCard(aceOfSpades, { rank: 'ACE', suit: 'HEARTS' })).toBe(false)
    expect(sameCard(aceOfSpades, { rank: 'KING', suit: 'SPADES' })).toBe(false)
  })

  it('are spoken as rank of suit', () => {
    expect(cardName(aceOfSpades)).toBe('Ace of spades')
    expect(cardName({ rank: 'TEN', suit: 'DIAMONDS' })).toBe('Ten of diamonds')
  })

  it('use digits for number cards and a letter for faces in the image path', () => {
    expect(cardImage({ rank: 'TEN', suit: 'HEARTS' })).toBe('/cards/10_of_hearts.png')
    expect(cardImage({ rank: 'TWO', suit: 'CLUBS' })).toBe('/cards/2_of_clubs.png')
    expect(cardImage({ rank: 'JACK', suit: 'DIAMONDS' })).toBe('/cards/J_of_diamonds.png')
    expect(cardImage(aceOfSpades)).toBe('/cards/A_of_spades.png')
  })

  it('all have a face image shipped under /public', () => {
    // Only the file names are needed, so nothing is imported.
    const shipped = Object.keys(import.meta.glob('/public/cards/*.png'))
    expect(shipped).toHaveLength(52)
    const missing = DECK.map(cardImage).filter((path) => !shipped.includes(`/public${path}`))
    expect(missing).toEqual([])
  })

  it('are found in a list by value, and never in a missing list', () => {
    const best: Card[] = [{ rank: 'KING', suit: 'HEARTS' }, { rank: 'ACE', suit: 'SPADES' }]
    expect(includesCard(best, aceOfSpades)).toBe(true)
    expect(includesCard(best, { rank: 'ACE', suit: 'CLUBS' })).toBe(false)
    expect(includesCard([], aceOfSpades)).toBe(false)
    expect(includesCard(null, aceOfSpades)).toBe(false)
    expect(includesCard(undefined, aceOfSpades)).toBe(false)
  })
})

describe('playerIdOfUser', () => {
  it('builds the seat id the server gives a registered user', () => {
    expect(playerIdOfUser(42)).toBe('u42')
  })
})
