// @vitest-environment jsdom
import { cleanup, render } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import { card, entry, handResult } from '../test/fixtures'
import type { HandResult } from '../types'
import { HandSummary } from './HandSummary'

afterEach(cleanup)

function renderSummary(result: HandResult, options: { viewer?: string | null; showBoard?: boolean } = {}) {
  const view = render(
    <HandSummary result={result} myPlayerId={options.viewer ?? null} showBoard={options.showBoard} />,
  )
  const all = <E extends Element = HTMLElement>(selector: string, within: ParentNode = view.container) =>
    Array.from(within.querySelectorAll<E>(selector))
  /** The row of the player with this name. */
  const row = (name: string): HTMLElement => {
    const found = all('.summary-row').find(
      (candidate) => candidate.querySelector('.summary-name')?.firstChild?.textContent === name,
    )
    if (found === undefined) {
      throw new Error(`No row for ${name}`)
    }
    return found
  }
  return {
    ...view,
    all,
    row,
    pots: () => all('.summary-pots li').map((pot) => pot.textContent),
    alts: (selector: string, within?: ParentNode) =>
      all<HTMLImageElement>(selector, within).map((image) => image.alt),
  }
}

const BOARD = [
  card('JACK', 'HEARTS'),
  card('SIX', 'HEARTS'),
  card('THREE', 'HEARTS'),
  card('TWO', 'HEARTS'),
  card('KING', 'CLUBS'),
]

/** Ada's ace makes a flush with the four hearts on the board; jade pairs the king; the bot folded. */
const CONTESTED = handResult({
  board: BOARD,
  pot: 240,
  pots: [{ amount: 240, winnerIds: ['u2'] }],
  entries: [
    entry('u2', {
      shown: true,
      cards: [card('ACE', 'HEARTS'), card('NINE', 'CLUBS')],
      handRank: 'FLUSH',
      bestCards: [
        card('ACE', 'HEARTS'),
        card('JACK', 'HEARTS'),
        card('SIX', 'HEARTS'),
        card('THREE', 'HEARTS'),
        card('TWO', 'HEARTS'),
      ],
      winner: true,
      won: 240,
      chips: 130,
    }),
    entry('u1', {
      shown: true,
      cards: [card('ACE'), card('KING', 'DIAMONDS')],
      handRank: 'PAIR',
      bestCards: [
        card('KING', 'DIAMONDS'),
        card('KING', 'CLUBS'),
        card('ACE'),
        card('JACK', 'HEARTS'),
        card('SIX', 'HEARTS'),
      ],
      chips: -110,
    }),
    entry('b1', { folded: true, chips: -20 }),
  ],
})

/** Everyone folded to Ada's big blind before the flop; the bot had put nothing in. */
const UNCONTESTED = handResult({
  pot: 15,
  pots: [{ amount: 15, winnerIds: ['u2'] }],
  entries: [
    entry('u2', { winner: true, won: 15, chips: 5 }),
    entry('u1', { folded: true, chips: -5 }),
    entry('b1', { folded: true, chips: 0 }),
  ],
})

describe('how the pots were split', () => {
  it('names a single pot and who took it', () => {
    expect(renderSummary(CONTESTED).pots()).toEqual(['Pot 240 to Ada'])
  })

  it('lists the main pot and each side pot with its own winners', () => {
    const summary = renderSummary({
      ...CONTESTED,
      pots: [
        { amount: 1500, winnerIds: ['u1', 'u2'] },
        { amount: 400, winnerIds: ['u2'] },
        { amount: 90, winnerIds: ['b1', 'u1', 'u2'] },
      ],
    })
    expect(summary.pots()).toEqual([
      'Main pot 1,500 to jade and Ada (split)',
      'Side pot 1 400 to Ada',
      'Side pot 2 90 to Bo, jade and Ada (split)',
    ])
  })

  it('still reads sensibly when a winner is missing from the entries', () => {
    const summary = renderSummary({ ...CONTESTED, pots: [{ amount: 240, winnerIds: ['u9'] }] })
    expect(summary.pots()).toEqual(['Pot 240 to a player'])
  })
})

describe("each player's line", () => {
  it('keeps the order the server sent: winners, shown hands, then folders', () => {
    const names = renderSummary(CONTESTED)
      .all('.summary-name')
      .map((name) => name.firstChild?.textContent)
    expect(names).toEqual(['Ada', 'jade', 'Bo'])
  })

  it('says what each player had, or why there is nothing to say', () => {
    const contested = renderSummary(CONTESTED)
    expect(contested.row('Ada').querySelector('.summary-rank')?.textContent).toBe('Flush')
    expect(contested.row('jade').querySelector('.summary-rank')?.textContent).toBe('Pair')
    expect(contested.row('Bo').querySelector('.summary-rank')?.textContent).toBe('Folded')
    contested.unmount()

    const uncontested = renderSummary(UNCONTESTED)
    expect(uncontested.row('Ada').querySelector('.summary-rank')?.textContent).toBe('Everyone else folded')
  })

  it('says "Not shown" for a losing hand that was mucked at the showdown', () => {
    const summary = renderSummary({
      ...CONTESTED,
      entries: [CONTESTED.entries[0], entry('u1', { chips: -110 })],
    })
    expect(summary.row('jade').querySelector('.summary-rank')?.textContent).toBe('Not shown')
    expect(summary.row('jade').querySelector('.summary-hidden')?.textContent).toBe('No cards shown')
  })

  it('tags the winner and the viewer', () => {
    const summary = renderSummary(CONTESTED, { viewer: 'u1' })
    expect(summary.all('.is-winner')).toEqual([summary.row('Ada')])
    expect(summary.row('Ada').querySelector('.tag-win')?.textContent).toBe('Winner')
    expect(summary.all('.is-me')).toEqual([summary.row('jade')])
    expect(summary.row('jade').querySelector('.tag-me')?.textContent).toBe('You')
    expect(summary.all('.is-folded')).toEqual([summary.row('Bo')])
    expect(summary.all('.tag-win, .tag-me')).toHaveLength(2)
  })

  it('shows the hole cards of hands that were shown, and only those', () => {
    const summary = renderSummary(CONTESTED)
    const adas = summary.row('Ada').querySelector('.summary-cards')
    expect(adas?.getAttribute('aria-label')).toBe("Ada's hole cards")
    expect(summary.alts('img', summary.row('Ada'))).toEqual(['Ace of hearts', 'Nine of clubs'])
    expect(summary.alts('img', summary.row('jade'))).toEqual(['Ace of spades', 'King of diamonds'])
    expect(summary.alts('img', summary.row('Bo'))).toEqual([])
    expect(summary.row('Bo').querySelector('.summary-hidden')?.textContent).toBe('No cards shown')
  })

  it("lights only the winner's hole cards that play", () => {
    const summary = renderSummary(CONTESTED)
    // Ada's nine of clubs is not one of her five hearts; jade lost, so nothing of theirs is lit.
    expect(summary.alts('.summary-rows img.is-win')).toEqual(['Ace of hearts'])
  })

  it('signs and colours what each player won or lost', () => {
    const summary = renderSummary(UNCONTESTED)
    const chips = (name: string) => summary.row(name).querySelector('.summary-chips')
    expect(chips('Ada')?.textContent).toBe('+5')
    expect(chips('Ada')?.classList.contains('delta-up')).toBe(true)
    expect(chips('Ada')?.getAttribute('aria-label')).toBe('+5 chips')
    expect(chips('jade')?.textContent).toBe('−5')
    expect(chips('jade')?.classList.contains('delta-down')).toBe(true)
    expect(chips('Bo')?.textContent).toBe('0')
    expect(chips('Bo')?.classList.contains('muted')).toBe(true)
  })
})

describe('the board', () => {
  it('is left to the live table unless asked for', () => {
    expect(renderSummary(CONTESTED).all('.summary-board')).toHaveLength(0)
  })

  it('is drawn for match history, with the winning cards lit and the rest dimmed', () => {
    const summary = renderSummary(CONTESTED, { showBoard: true })
    expect(summary.alts('.summary-board img')).toEqual([
      'Jack of hearts',
      'Six of hearts',
      'Three of hearts',
      'Two of hearts',
      'King of clubs',
    ])
    expect(summary.alts('.summary-board img.is-win')).toEqual([
      'Jack of hearts',
      'Six of hearts',
      'Three of hearts',
      'Two of hearts',
    ])
    expect(summary.alts('.summary-board img.is-dim')).toEqual(['King of clubs'])
  })

  it('is neither lit nor dimmed when the hand was won without a showdown', () => {
    const summary = renderSummary({ ...UNCONTESTED, board: BOARD.slice(0, 3) }, { showBoard: true })
    expect(summary.all('.summary-board img')).toHaveLength(3)
    expect(summary.all('.summary-board .is-win, .summary-board .is-dim')).toHaveLength(0)
  })

  it('is replaced by a note when the hand ended before the flop', () => {
    const summary = renderSummary(UNCONTESTED, { showBoard: true })
    expect(summary.all('.summary-board')).toHaveLength(0)
    expect(summary.queryByText('The hand ended before the flop.')).not.toBeNull()
  })
})
