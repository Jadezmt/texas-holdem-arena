// @vitest-environment jsdom
import { act, cleanup, fireEvent, render } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { card, entry, handResult, handView, player, snapshot, turn } from '../test/fixtures'
import type { HandView, RoomSnapshot } from '../types'
import { PokerTable } from './PokerTable'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

interface Options {
  hand?: HandView | null
  /** Who is looking; null for a spectator. Jade unless a test says otherwise. */
  viewer?: string | null
  canManage?: boolean
  busy?: boolean
  clockSkewMs?: number
  children?: ReactNode
}

function renderTable(room: RoomSnapshot, options: Options = {}) {
  const hand = options.hand ?? null
  const onAddBot = vi.fn<() => void>()
  const onRemoveBot = vi.fn<(playerId: string) => void>()
  const view = render(
    <PokerTable
      state={{ room, hand, clockSkewMs: options.clockSkewMs ?? 0 }}
      room={room}
      hand={hand}
      myPlayerId={options.viewer === undefined ? 'u1' : options.viewer}
      canManage={options.canManage ?? false}
      busy={options.busy ?? false}
      onAddBot={onAddBot}
      onRemoveBot={onRemoveBot}
    >
      {options.children}
    </PokerTable>,
  )
  const all = <E extends Element = HTMLElement>(selector: string, within: ParentNode = view.container) =>
    Array.from(within.querySelectorAll<E>(selector))
  const nameOf = (pod: Element) => pod.querySelector('.seat-name')?.firstChild?.textContent
  /** The seat of the player with this name. */
  const seat = (name: string): HTMLElement => {
    const pod = all('.seat-pod').find((candidate) => nameOf(candidate) === name)
    if (pod === undefined) {
      throw new Error(`Nobody called ${name} is seated`)
    }
    return pod
  }
  return {
    ...view,
    onAddBot,
    onRemoveBot,
    all,
    seat,
    seatNames: () => all('.seat-pod:not(.seat-empty)').map(nameOf),
    label: (name: string) => seat(name).querySelector('.seat-label'),
    markers: (name: string) => all('.marker', seat(name)).map((marker) => marker.title),
    cardNames: (within: ParentNode) => all<HTMLImageElement>('img.card', within).map((image) => image.alt),
  }
}

/** The turn card is out: jade's ace-king has paired the king. */
const TURN_BOARD = [card('KING', 'CLUBS'), card('SEVEN', 'DIAMONDS'), card('TWO'), card('NINE', 'HEARTS')]
const PAIR_OF_KINGS = handView({
  handRank: 'PAIR',
  bestCards: [
    card('KING', 'HEARTS'),
    card('KING', 'CLUBS'),
    card('ACE'),
    card('NINE', 'HEARTS'),
    card('SEVEN', 'DIAMONDS'),
  ],
})

/** Ada's heart flush beats jade's pair; the bot folded along the way. */
const SHOWDOWN = snapshot({
  status: 'SHOWDOWN',
  street: 'RIVER',
  pot: 0,
  board: [card('JACK', 'HEARTS'), card('SIX', 'HEARTS'), card('THREE', 'HEARTS'), card('KING', 'CLUBS'), card('TWO')],
  players: [player('u1'), player('u2'), player('b1', { folded: true })],
  showdown: handResult({
    board: [card('JACK', 'HEARTS'), card('SIX', 'HEARTS'), card('THREE', 'HEARTS'), card('KING', 'CLUBS'), card('TWO')],
    pot: 240,
    pots: [{ amount: 240, winnerIds: ['u2'] }],
    entries: [
      entry('u2', {
        shown: true,
        cards: [card('ACE', 'HEARTS'), card('NINE', 'HEARTS')],
        handRank: 'FLUSH',
        bestCards: [
          card('ACE', 'HEARTS'),
          card('JACK', 'HEARTS'),
          card('NINE', 'HEARTS'),
          card('SIX', 'HEARTS'),
          card('THREE', 'HEARTS'),
        ],
        winner: true,
        won: 240,
        chips: 130,
      }),
      entry('u1', {
        shown: true,
        cards: [card('ACE'), card('KING', 'HEARTS')],
        handRank: 'PAIR',
        bestCards: [card('KING', 'HEARTS'), card('KING', 'CLUBS'), card('ACE'), card('JACK', 'HEARTS'), card('SIX', 'HEARTS')],
        chips: -110,
      }),
      entry('b1', { folded: true, chips: -20 }),
    ],
  }),
})

describe("the viewer's made hand", () => {
  const playing = snapshot({ street: 'TURN', board: TURN_BOARD })

  it('is spelled out on their own seat while they are in the hand', () => {
    const table = renderTable(playing, { hand: PAIR_OF_KINGS })
    const pills = table.all('.made-hand')
    expect(pills).toHaveLength(1)
    expect(table.seat('jade').contains(pills[0])).toBe(true)
    expect(pills[0].textContent).toBe('Pair of Kings')
    expect(pills[0].getAttribute('aria-label')).toBe('Your hand: Pair of Kings')
  })

  it.each<[string, RoomSnapshot, HandView | null]>([
    ['they have folded', snapshot({ players: [player('u1', { folded: true }), player('u2')] }), PAIR_OF_KINGS],
    ['they were not dealt in', snapshot({ players: [player('u1', { inHand: false }), player('u2')] }), PAIR_OF_KINGS],
    ['the hand has reached the showdown', SHOWDOWN, PAIR_OF_KINGS],
    ['the table is between matches', snapshot({ status: 'WAITING' }), PAIR_OF_KINGS],
    ['the server has not ranked the hand yet', playing, handView()],
    ['their cards have not arrived', playing, null],
  ])('is hidden when %s', (_reason, room, hand) => {
    expect(renderTable(room, { hand }).all('.made-hand')).toHaveLength(0)
  })

  it('is never shown to a spectator', () => {
    expect(renderTable(playing, { hand: PAIR_OF_KINGS, viewer: null }).all('.made-hand')).toHaveLength(0)
  })
})

describe('seating', () => {
  it('puts the viewer at the bottom and everyone else after them in seat order', () => {
    const table = renderTable(snapshot(), { viewer: 'u2' })
    expect(table.seatNames()).toEqual(['Ada', 'Bo', 'jade'])

    const [mine, left, right] = table.all('.seat-slot')
    expect(mine.classList.contains('side-bottom')).toBe(true)
    expect(mine.classList.contains('slot-me')).toBe(true)
    expect(left.classList.contains('side-left')).toBe(true)
    expect(right.classList.contains('side-right')).toBe(true)
    expect(table.all('.slot-me')).toHaveLength(1)
    expect(table.seat('Ada').classList.contains('is-me')).toBe(true)
    expect(table.seat('Ada').querySelector('.seat-name')?.textContent).toBe('Ada (you)')
  })

  it('shows a spectator the table in plain seat order, with no seat marked as theirs', () => {
    const table = renderTable(snapshot(), { viewer: null })
    expect(table.seatNames()).toEqual(['jade', 'Ada', 'Bo'])
    expect(table.all('.is-me, .slot-me')).toHaveLength(0)
  })

  it('draws every chair between matches but only the players during one', () => {
    const waiting = renderTable(snapshot({ status: 'WAITING', maxPlayers: 6 }))
    expect(waiting.all('.seat-slot')).toHaveLength(6)
    expect(waiting.all('.seat-empty')).toHaveLength(3)
    expect(waiting.all('.felt-wrap.felt-waiting.seats-6')).toHaveLength(1)
    waiting.unmount()

    const playing = renderTable(snapshot({ maxPlayers: 6 }))
    expect(playing.all('.seat-slot')).toHaveLength(3)
    expect(playing.all('.seat-empty')).toHaveLength(0)
    expect(playing.all('.felt-wrap.felt-playing.seats-3')).toHaveLength(1)
  })

  it('lets whoever manages the table add a bot, from the first empty chair only', () => {
    const table = renderTable(snapshot({ status: 'WAITING', maxPlayers: 6 }), { canManage: true })
    const empty = table.all('.seat-empty')
    const buttons = table.all<HTMLButtonElement>('.seat-empty button')
    expect(buttons).toHaveLength(1)
    expect(buttons[0].textContent).toBe('Add bot')
    expect(empty[0].contains(buttons[0])).toBe(true)

    fireEvent.click(buttons[0])
    expect(table.onAddBot).toHaveBeenCalledOnce()
  })

  it('offers nobody else the add-bot button, and holds it while a request is running', () => {
    const waiting = snapshot({ status: 'WAITING', maxPlayers: 6 })
    const guest = renderTable(waiting)
    expect(guest.all('.seat-empty button')).toHaveLength(0)
    guest.unmount()

    const busy = renderTable(waiting, { canManage: true, busy: true })
    expect(busy.all<HTMLButtonElement>('.seat-empty button')[0].disabled).toBe(true)
  })

  it('lets bots be removed, but never people', () => {
    const table = renderTable(snapshot({ status: 'WAITING' }), { canManage: true })
    const remove = table.all<HTMLButtonElement>('.seat-remove')
    expect(remove).toHaveLength(1)
    expect(table.seat('Bo').contains(remove[0])).toBe(true)
    expect(remove[0].getAttribute('aria-label')).toBe('Remove Bo')

    fireEvent.click(remove[0])
    expect(table.onRemoveBot).toHaveBeenCalledExactlyOnceWith('b1')
  })

  it('shows no remove button to a player who does not manage the table', () => {
    expect(renderTable(snapshot({ status: 'WAITING' })).all('.seat-remove')).toHaveLength(0)
  })

  it('holds the start controls in the middle between matches, and the board during one', () => {
    const controls = <button type="button">Start match</button>
    const waiting = renderTable(snapshot({ status: 'WAITING' }), { children: controls })
    expect(waiting.queryByText('Start match')).not.toBeNull()
    expect(waiting.all('.board, .pot')).toHaveLength(0)
    waiting.unmount()

    const playing = renderTable(snapshot(), { children: controls })
    expect(playing.queryByText('Start match')).toBeNull()
    expect(playing.all('.board')).toHaveLength(1)
  })
})

describe('dealer and blind markers', () => {
  it('sit on the seats the server names', () => {
    const table = renderTable(snapshot())
    expect(table.markers('jade')).toEqual(['Dealer button'])
    expect(table.markers('Ada')).toEqual(['Small blind'])
    expect(table.markers('Bo')).toEqual(['Big blind'])
    expect(table.seat('Ada').querySelector('.marker')?.textContent).toBe('SB')
    expect(table.seat('Bo').querySelector('.marker')?.textContent).toBe('BB')
  })

  it('give a heads-up dealer the small blind as well', () => {
    const table = renderTable(
      snapshot({ players: [player('u1'), player('u2')], dealerId: 'u1', smallBlindId: 'u1', bigBlindId: 'u2' }),
    )
    expect(table.markers('jade')).toEqual(['Dealer button', 'Small blind'])
    expect(table.markers('Ada')).toEqual(['Big blind'])
  })

  it('give way between matches to a host tag and ratings', () => {
    const table = renderTable(
      snapshot({ status: 'WAITING', hostPlayerId: 'u2', players: [player('u1', { rating: 1040 }), player('u2')] }),
    )
    expect(table.all('.marker')).toHaveLength(0)
    expect(table.all('.tag-host')).toHaveLength(1)
    expect(table.seat('Ada').querySelector('.tag-host')?.textContent).toBe('Host')
    expect(table.seat('jade').querySelector('.seat-stack')?.textContent).toBe('Rating 1040')
  })
})

describe('a seat during a hand', () => {
  it('shows the viewer their own cards and everyone else two card backs', () => {
    const table = renderTable(snapshot(), { hand: handView() })
    const mine = table.seat('jade').querySelector('.seat-cards')
    expect(mine?.getAttribute('aria-label')).toBe('Your hole cards')
    expect(table.cardNames(table.seat('jade'))).toEqual(['Ace of spades', 'King of hearts'])

    const theirs = table.seat('Ada').querySelector('.seat-cards')
    expect(theirs?.getAttribute('aria-label')).toBe('Ada holds two cards')
    expect(table.all('.card-back', table.seat('Ada'))).toHaveLength(2)
    expect(table.cardNames(table.seat('Ada'))).toEqual([])
  })

  it('turns hole cards face up once the server makes them public', () => {
    const table = renderTable(
      snapshot({
        players: [
          player('u1'),
          player('u2', { allIn: true, holeCards: [card('QUEEN', 'DIAMONDS'), card('QUEEN', 'CLUBS')] }),
        ],
      }),
      { hand: handView() },
    )
    expect(table.seat('Ada').querySelector('.seat-cards')?.getAttribute('aria-label')).toBe("Ada's hole cards")
    expect(table.cardNames(table.seat('Ada'))).toEqual(['Queen of diamonds', 'Queen of clubs'])
    expect(table.all('.card-back', table.seat('Ada'))).toHaveLength(0)
  })

  it("points out the cards that make the viewer's hand, in their seat and on the board", () => {
    const table = renderTable(snapshot({ street: 'TURN', board: TURN_BOARD }), { hand: PAIR_OF_KINGS })
    const made = table.all<HTMLImageElement>('img.card.is-made').map((image) => image.alt)
    expect(made).toEqual([
      'King of clubs',
      'Seven of diamonds',
      'Nine of hearts',
      'Ace of spades',
      'King of hearts',
    ])
    // The two of spades plays no part, but nothing is dimmed until there is a winner.
    expect(table.all('.is-dim, .is-win')).toHaveLength(0)
  })

  it('greys out a folded seat and takes its cards away', () => {
    const table = renderTable(
      snapshot({
        players: [
          player('u1'),
          player('u2', { folded: true, lastAction: { type: 'FOLD', amount: 0 } }),
          player('b1'),
        ],
      }),
    )
    expect(table.seat('Ada').classList.contains('is-folded')).toBe(true)
    expect(table.seat('Ada').querySelector('.seat-cards')).toBeNull()
    expect(table.label('Ada')?.textContent).toBe('Fold')
    expect(table.label('Ada')?.classList.contains('tone-fold')).toBe(true)
    expect(table.seat('Bo').classList.contains('is-folded')).toBe(false)
    expect(table.all('.card-back', table.seat('Bo'))).toHaveLength(2)
  })

  it('lays the chips a seat has bet on this street beside it', () => {
    const table = renderTable(snapshot({ players: [player('u1'), player('u2', { bet: 1500 }), player('b1')] }))
    const spots = table.all('.bet-spot')
    expect(spots).toHaveLength(1)
    expect(table.seat('Ada').contains(spots[0])).toBe(true)
    expect(spots[0].textContent).toBe('1,500')
    expect(spots[0].getAttribute('aria-label')).toBe('1,500 chips bet')
  })

  it('marks whose turn it is, and says when that player is away', () => {
    const acting = snapshot({ turn: turn({ playerId: 'u2' }) })
    const table = renderTable(acting)
    expect(table.all('.is-turn')).toEqual([table.seat('Ada')])
    expect(table.label('Ada')?.textContent).toBe('To act')
    expect(table.label('Ada')?.classList.contains('tone-turn')).toBe(true)
    table.unmount()

    const away = renderTable({
      ...acting,
      players: [player('u1'), player('u2', { connected: false }), player('b1')],
    })
    expect(away.label('Ada')?.textContent).toBe('Away')
    expect(away.seat('Ada').classList.contains('is-offline')).toBe(true)
  })

  it('shows what each seat last did, toned by how aggressive it was', () => {
    const table = renderTable(
      snapshot({
        players: [
          player('u1', { lastAction: { type: 'CALL', amount: 60 } }),
          player('u2', { lastAction: { type: 'RAISE', amount: 60 } }),
          player('b1', { lastAction: { type: 'BIG_BLIND', amount: 10 } }),
        ],
      }),
    )
    expect(table.label('jade')?.textContent).toBe('Call 60')
    expect(table.label('jade')?.classList.contains('tone-call')).toBe(true)
    expect(table.label('Ada')?.textContent).toBe('Raise to 60')
    expect(table.label('Ada')?.classList.contains('tone-raise')).toBe(true)
    expect(table.label('Bo')?.textContent).toBe('Big blind 10')
    expect(table.label('Bo')?.classList.contains('tone-blind')).toBe(true)
  })

  it('flags an all-in seat exactly once', () => {
    const table = renderTable(
      snapshot({
        players: [
          // Called for less than the bet: the action alone does not say the stack is gone.
          player('u1', { allIn: true, stack: 0, lastAction: { type: 'CALL', amount: 60 } }),
          player('u2', { allIn: true, stack: 0, lastAction: { type: 'ALL_IN', amount: 500 } }),
          // All-in on an earlier street: the new street has wiped the action.
          player('b1', { allIn: true, stack: 0 }),
        ],
      }),
    )
    expect(table.label('jade')?.firstChild?.textContent).toBe('Call 60')
    expect(table.label('jade')?.querySelector('.tag-allin')?.textContent).toBe('All-in')
    expect(table.label('Ada')?.textContent).toBe('All-in 500')
    expect(table.label('Bo')?.textContent).toBe('All-in')
    expect(table.label('Bo')?.classList.contains('tone-raise')).toBe(true)
    expect(table.all('.tag-allin')).toHaveLength(1)
  })

  it('shows stacks with thousands separators, and "Out" for a player who has busted', () => {
    const table = renderTable(
      snapshot({
        players: [
          player('u1', { stack: 1250 }),
          player('u2', { stack: 300, inHand: false }),
          player('b1', { stack: 0, inHand: false }),
        ],
      }),
    )
    expect(table.seat('jade').querySelector('.seat-stack')?.getAttribute('aria-label')).toBe('1,250 chips')
    expect(table.seat('jade').classList.contains('is-out')).toBe(false)

    // Not in this hand, but still has chips for the next one.
    expect(table.seat('Ada').classList.contains('is-out')).toBe(true)
    expect(table.seat('Ada').querySelector('.seat-stack')?.textContent).toBe('300')
    expect(table.seat('Ada').querySelector('.seat-cards')).toBeNull()

    expect(table.seat('Bo').classList.contains('is-out')).toBe(true)
    expect(table.seat('Bo').querySelector('.seat-stack')?.textContent).toBe('Out')
  })

  it('tells a player who is sitting out from one who has only lost their connection', () => {
    const table = renderTable(
      snapshot({
        players: [player('u1'), player('u2', { sittingOut: true }), player('b1', { connected: false })],
      }),
    )
    expect(table.label('Ada')?.textContent).toBe('Sitting out')
    expect(table.label('Bo')?.textContent).toBe('Offline')
    expect(table.all('.is-offline')).toEqual([table.seat('Ada'), table.seat('Bo')])
    expect(table.label('jade')?.textContent).toBe('')
  })
})

describe('the turn clock', () => {
  const NOW = 1_000_000
  const timed = snapshot({ turn: turn({ playerId: 'u2' }), deadlineEpochMs: NOW + 12_000 })

  it('drains under the acting seat and turns urgent in the last five seconds', () => {
    vi.useFakeTimers({ now: NOW })
    const table = renderTable(timed)
    const clocks = table.all('[role=timer]')
    expect(clocks).toHaveLength(1)
    expect(table.seat('Ada').contains(clocks[0])).toBe(true)
    expect(clocks[0].getAttribute('aria-label')).toBe('12 seconds left')
    expect(clocks[0].classList.contains('is-urgent')).toBe(false)
    const fill = table.all('.turn-clock-fill')[0]
    expect(fill.style.transform).toBe('scaleX(1)')

    act(() => {
      vi.advanceTimersByTime(9_000)
    })
    expect(clocks[0].getAttribute('aria-label')).toBe('3 seconds left')
    expect(clocks[0].classList.contains('is-urgent')).toBe(true)
    expect(fill.style.transform).toBe('scaleX(0.25)')
  })

  it('counts against the server clock when the local one is off', () => {
    vi.useFakeTimers({ now: NOW })
    // The server is two seconds ahead of this machine, so two of the twelve are already gone.
    const table = renderTable(timed, { clockSkewMs: 2_000 })
    expect(table.all('[role=timer]')[0].getAttribute('aria-label')).toBe('10 seconds left')
  })

  it('is not drawn when the turn has no deadline', () => {
    const table = renderTable(snapshot({ turn: turn({ playerId: 'u2' }), deadlineEpochMs: null }))
    expect(table.all('[role=timer]')).toHaveLength(0)
  })
})

describe('the middle of the table', () => {
  it('shows the board as far as it has been dealt, the street and the pot', () => {
    const table = renderTable(
      snapshot({ street: 'FLOP', pot: 1250, board: TURN_BOARD.slice(0, 3), turn: turn() }),
    )
    expect(table.cardNames(table.all('.board')[0])).toEqual(['King of clubs', 'Seven of diamonds', 'Two of spades'])
    expect(table.all('.board-slot')).toHaveLength(2)
    expect(table.all('.street')[0].textContent).toBe('Flop')
    expect(table.all('.pot')[0].getAttribute('aria-label')).toBe('Pot: 1,250 chips')
    expect(table.all('.pot-amount')[0].textContent).toBe('1,250')
  })

  it('says all-in beside the street while the board runs out with nobody to act', () => {
    const table = renderTable(snapshot({ street: 'TURN', board: TURN_BOARD, turn: null }))
    expect(table.all('.street')[0].textContent).toBe('Turn · all-in')
  })

  it('lights the winning five at a showdown and dims the rest of the board', () => {
    const table = renderTable(SHOWDOWN, { hand: handView() })
    expect(table.all('.street')[0].textContent).toBe('Showdown')

    const board = table.all('.board')[0]
    expect(table.all<HTMLImageElement>('img.is-win', board).map((image) => image.alt)).toEqual([
      'Jack of hearts',
      'Six of hearts',
      'Three of hearts',
    ])
    expect(table.all<HTMLImageElement>('img.is-dim', board).map((image) => image.alt)).toEqual([
      'King of clubs',
      'Two of spades',
    ])
    expect(table.all('.is-made')).toHaveLength(0)
    // The pot has already been paid out of the live snapshot; the result still says how big it was.
    expect(table.all('.pot-amount')[0].textContent).toBe('240')
  })

  it('names every shown hand at a showdown and credits the winner', () => {
    const table = renderTable(SHOWDOWN, { hand: handView() })
    expect(table.all('.is-winner')).toEqual([table.seat('Ada')])
    expect(table.seat('Ada').querySelector('.seat-won')?.textContent).toBe('+240')
    expect(table.label('Ada')?.textContent).toBe('Flush')
    expect(table.label('Ada')?.classList.contains('tone-win')).toBe(true)
    expect(table.cardNames(table.seat('Ada'))).toEqual(['Ace of hearts', 'Nine of hearts'])
    expect(table.all('img.is-win', table.seat('Ada'))).toHaveLength(2)

    expect(table.label('jade')?.textContent).toBe('Pair')
    expect(table.label('jade')?.classList.contains('tone-idle')).toBe(true)
    expect(table.all('img.is-win', table.seat('jade'))).toHaveLength(0)
    expect(table.seat('jade').querySelector('.seat-won')).toBeNull()

    expect(table.label('Bo')?.textContent).toBe('Folded')
    expect(table.seat('Bo').querySelector('.seat-cards')).toBeNull()
  })

  it('calls it "Hand over" when everyone else folded, and keeps the winner\'s cards hidden', () => {
    const table = renderTable(
      snapshot({
        status: 'SHOWDOWN',
        players: [player('u1', { folded: true }), player('u2'), player('b1', { folded: true })],
        showdown: handResult({
          pot: 30,
          pots: [{ amount: 30, winnerIds: ['u2'] }],
          entries: [
            entry('u2', { winner: true, won: 30, chips: 20 }),
            entry('u1', { folded: true, chips: -10 }),
            entry('b1', { folded: true, chips: -10 }),
          ],
        }),
      }),
    )
    expect(table.all('.street')[0].textContent).toBe('Hand over')
    expect(table.label('Ada')?.textContent).toBe('Wins')
    expect(table.seat('Ada').querySelector('.seat-won')?.textContent).toBe('+30')
    expect(table.all('.card-back', table.seat('Ada'))).toHaveLength(2)
    expect(table.cardNames(table.container)).toEqual([])
  })
})
