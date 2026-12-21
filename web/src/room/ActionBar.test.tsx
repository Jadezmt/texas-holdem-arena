// @vitest-environment jsdom
import { act, cleanup, fireEvent, render } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { BetContext } from '../game/betting'
import { RealtimeContext, type RealtimeApi } from '../realtime/realtimeContext'
import { turn } from '../test/fixtures'
import type { ActionRequest, TurnOptions } from '../types'
import { ActionBar } from './ActionBar'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

/** Ada bet 20 into a pot of 30; jade has put nothing in on this street. */
const FACING_A_BET: BetContext = { pot: 50, currentBet: 20, myBet: 0 }

interface Options {
  turn?: TurnOptions
  context?: BetContext
  stack?: number
  connected?: boolean
  /** What the socket reports back: false means nothing was sent. */
  delivered?: boolean
}

function renderBar(options: Options = {}) {
  const onAct = vi.fn<(request: ActionRequest) => boolean>(() => options.delivered ?? true)
  const subscribers = new Map<string, (body: unknown) => void>()
  const realtime: RealtimeApi = {
    status: 'connected',
    epoch: 1,
    subscribe: <T,>(destination: string, onMessage: (body: T) => void) => {
      subscribers.set(destination, (body) => onMessage(body as T))
      return () => subscribers.delete(destination)
    },
    publish: () => true,
  }
  const view = render(
    <RealtimeContext.Provider value={realtime}>
      <ActionBar
        turn={options.turn ?? turn()}
        context={options.context ?? FACING_A_BET}
        stack={options.stack ?? 500}
        connected={options.connected ?? true}
        onAct={onAct}
      />
    </RealtimeContext.Provider>,
  )
  const find = <E extends HTMLElement>(selector: string) => view.container.querySelector<E>(selector)
  const need = <E extends HTMLElement>(selector: string): E => {
    const element = find<E>(selector)
    if (element === null) {
      throw new Error(`Nothing matches ${selector}`)
    }
    return element
  }
  return {
    ...view,
    onAct,
    find,
    form: () => need<HTMLFormElement>('form.action-bar'),
    button: (selector: string) => need<HTMLButtonElement>(selector),
    input: () => need<HTMLInputElement>('#raise-input'),
    slider: () => need<HTMLInputElement>('#raise-slider'),
    /** The server rejecting the last action, on the player's private error queue. */
    reject: (message: string) => act(() => subscribers.get('/user/queue/errors')?.({ message })),
    controls: () =>
      Array.from(view.container.querySelectorAll<HTMLButtonElement | HTMLInputElement>('button, input')),
  }
}

const type = (input: HTMLInputElement, value: string) => fireEvent.change(input, { target: { value } })

describe('which moves are offered', () => {
  it('offers fold, call and raise when facing a bet', () => {
    const bar = renderBar()
    expect(bar.button('[data-action=fold]').textContent).toBe('Fold F')
    expect(bar.button('[data-action=call]').textContent).toBe('Call 20 C')
    expect(bar.button('[data-action=raise]').textContent).toBe('Raise to 40 R')
    expect(bar.find('[data-action=check]')).toBeNull()
  })

  it('offers a free check, and no fold, when nothing is owed', () => {
    const bar = renderBar({
      turn: turn({ toCall: 0, minRaiseTo: 10 }),
      context: { pot: 30, currentBet: 0, myBet: 0 },
    })
    expect(bar.find('[data-action=fold]')).toBeNull()
    expect(bar.find('[data-action=call]')).toBeNull()
    expect(bar.button('[data-action=check]').textContent).toBe('Check C')
    // Nobody has bet on this street, so the first chips in are a bet rather than a raise.
    expect(bar.button('[data-action=raise]').textContent).toBe('Bet 10 R')
  })

  it('calls it a raise when the big blind checks their option', () => {
    const bar = renderBar({
      turn: turn({ toCall: 0, minRaiseTo: 20 }),
      context: { pot: 20, currentBet: 10, myBet: 10 },
    })
    expect(bar.button('[data-action=check]').textContent).toBe('Check C')
    expect(bar.button('[data-action=raise]').textContent).toBe('Raise to 20 R')
  })

  it('offers no raise at all when the server does not allow one', () => {
    const bar = renderBar({ turn: turn({ canRaise: false }) })
    expect(bar.find('[data-action=raise]')).toBeNull()
    expect(bar.find('.raise-row')).toBeNull()
    expect(bar.find('#raise-input')).toBeNull()
    expect(bar.find('#raise-slider')).toBeNull()
    expect(bar.find('[data-action=fold]')).not.toBeNull()
    expect(bar.find('[data-action=call]')).not.toBeNull()
  })

  it('leaves a single all-in button when a shove is the only raise left', () => {
    const bar = renderBar({ turn: turn({ minRaiseTo: 35, maxRaiseTo: 35 }), stack: 35 })
    expect(bar.find('.raise-row')).toBeNull()
    const shove = bar.button('[data-action=raise]')
    expect(shove.textContent).toBe('All-in 35')
    expect(shove.classList.contains('is-all-in')).toBe(true)

    fireEvent.click(shove)
    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'RAISE', amount: 35 })
  })

  it('says so when calling takes the last chips', () => {
    const bar = renderBar({ turn: turn({ toCall: 20, canRaise: false }), stack: 20 })
    expect(bar.button('[data-action=call]').textContent).toBe('Call 20 (all-in) C')
  })
})

describe('sending a move', () => {
  it('folds with the action id the server asked with', () => {
    const bar = renderBar()
    fireEvent.click(bar.button('[data-action=fold]'))
    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'FOLD' })
  })

  it('calls when chips are owed and checks when they are not', () => {
    const facing = renderBar()
    fireEvent.click(facing.button('[data-action=call]'))
    expect(facing.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'CALL' })

    const free = renderBar({ turn: turn({ actionId: 8, toCall: 0 }) })
    fireEvent.click(free.button('[data-action=check]'))
    expect(free.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 8, type: 'CHECK' })
  })

  it('turns every control off once a move is on its way, so a double click acts once', () => {
    const bar = renderBar()
    const call = bar.button('[data-action=call]')
    fireEvent.click(call)
    fireEvent.click(call)
    expect(bar.onAct).toHaveBeenCalledTimes(1)
    expect(bar.controls().every((control) => control.disabled)).toBe(true)
  })

  it('stays usable when the socket was down and nothing was sent', () => {
    const bar = renderBar({ delivered: false })
    fireEvent.click(bar.button('[data-action=call]'))
    expect(bar.controls().some((control) => control.disabled)).toBe(false)

    fireEvent.click(bar.button('[data-action=fold]'))
    expect(bar.onAct).toHaveBeenCalledTimes(2)
  })

  it('turns the controls back on when the server rejects the move', () => {
    const bar = renderBar()
    fireEvent.click(bar.button('[data-action=call]'))
    expect(bar.button('[data-action=call]').disabled).toBe(true)

    bar.reject('Not your turn')
    expect(bar.controls().some((control) => control.disabled)).toBe(false)
  })

  it('turns the controls back on after four seconds of silence', () => {
    vi.useFakeTimers()
    const bar = renderBar()
    fireEvent.click(bar.button('[data-action=call]'))

    act(() => {
      vi.advanceTimersByTime(3999)
    })
    expect(bar.button('[data-action=call]').disabled).toBe(true)

    act(() => {
      vi.advanceTimersByTime(1)
    })
    expect(bar.button('[data-action=call]').disabled).toBe(false)
  })

  it('is switched off, with an explanation, while reconnecting', () => {
    const bar = renderBar({ connected: false })
    expect(bar.controls().every((control) => control.disabled)).toBe(true)
    expect(bar.getByRole('status').textContent).toContain('Reconnecting')

    fireEvent.keyDown(document.body, { key: 'c' })
    expect(bar.onAct).not.toHaveBeenCalled()
  })

  it('shows no reconnecting note while connected', () => {
    expect(renderBar().queryByRole('status')).toBeNull()
  })
})

describe('sizing a raise', () => {
  it('starts at the minimum raise, with slider and box bounded by the legal range', () => {
    const bar = renderBar()
    expect(bar.input().value).toBe('40')
    expect(bar.slider().value).toBe('40')
    for (const control of [bar.input(), bar.slider()]) {
      expect(control.min).toBe('40')
      expect(control.max).toBe('500')
    }
    expect(bar.button('[data-size=min]').classList.contains('is-active')).toBe(true)
  })

  it.each([
    ['min', 'Min', '40', 'Raise to 40 R'],
    // Call 20, then half of the 70 the pot would hold: 20 + 35.
    ['half', '½ pot', '55', 'Raise to 55 R'],
    ['pot', 'Pot', '90', 'Raise to 90 R'],
    ['allin', 'All-in', '500', 'All-in 500 R'],
  ])('the %s shortcut sets the amount', (key, label, amount, raiseText) => {
    const bar = renderBar()
    const shortcut = bar.button(`[data-size=${key}]`)
    expect(shortcut.textContent).toBe(label)

    fireEvent.click(shortcut)
    expect(bar.input().value).toBe(amount)
    expect(bar.slider().value).toBe(amount)
    expect(bar.button('[data-action=raise]').textContent).toBe(raiseText)
    const active = bar.container.querySelectorAll('.raise-sizes .is-active')
    expect(Array.from(active)).toEqual([shortcut])
  })

  it('paints the raise button as all-in only at the top of the range', () => {
    const bar = renderBar()
    const raise = bar.button('[data-action=raise]')
    expect(raise.classList.contains('is-all-in')).toBe(false)
    fireEvent.click(bar.button('[data-size=allin]'))
    expect(raise.classList.contains('is-all-in')).toBe(true)
    fireEvent.click(bar.button('[data-size=pot]'))
    expect(raise.classList.contains('is-all-in')).toBe(false)
  })

  it('does not offer a short stack several ways to move all-in', () => {
    // A pot-sized raise would be 90, more than the 80 this stack can reach.
    const bar = renderBar({ turn: turn({ maxRaiseTo: 80 }), stack: 80 })
    const keys = Array.from(bar.container.querySelectorAll<HTMLElement>('[data-size]')).map(
      (shortcut) => shortcut.dataset.size,
    )
    expect(keys).toEqual(['min', 'half', 'allin'])
  })

  it('follows the slider', () => {
    const bar = renderBar()
    type(bar.slider(), '120')
    expect(bar.input().value).toBe('120')
    expect(bar.button('[data-action=raise]').textContent).toBe('Raise to 120 R')
    expect(bar.slider().getAttribute('aria-valuetext')).toBe('120 chips')
  })

  it('follows an amount typed into the box', () => {
    const bar = renderBar()
    type(bar.input(), '250')
    expect(bar.slider().value).toBe('250')
    expect(bar.button('[data-action=raise]').textContent).toBe('Raise to 250 R')
  })

  it('holds a typed amount above the stack down to all-in', () => {
    const bar = renderBar()
    type(bar.input(), '9999')
    expect(bar.button('[data-action=raise]').textContent).toBe('All-in 500 R')
    // The box keeps what was typed until the player leaves it.
    expect(bar.input().value).toBe('9999')
    fireEvent.blur(bar.input())
    expect(bar.input().value).toBe('500')
  })

  it('lifts a typed amount below the minimum raise up to it', () => {
    const bar = renderBar()
    fireEvent.click(bar.button('[data-size=pot]'))
    type(bar.input(), '5')
    expect(bar.button('[data-action=raise]').textContent).toBe('Raise to 40 R')
    fireEvent.blur(bar.input())
    expect(bar.input().value).toBe('40')
  })

  it('raises to the chosen amount', () => {
    const bar = renderBar()
    type(bar.input(), '120')
    fireEvent.click(bar.button('[data-action=raise]'))
    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'RAISE', amount: 120 })
  })

  it('clamps whatever is in the box when the form is submitted', () => {
    const bar = renderBar()
    type(bar.input(), '9999')
    fireEvent.submit(bar.form())
    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'RAISE', amount: 500 })
    expect(bar.input().value).toBe('500')
  })

  it('sends the amount on the button when the box has been emptied', () => {
    const bar = renderBar()
    fireEvent.click(bar.button('[data-size=pot]'))
    const potRaise = Number(bar.input().value)
    const label = bar.button('[data-action=raise]').textContent
    expect(potRaise).toBeGreaterThan(Number(bar.input().min))

    type(bar.input(), '')
    expect(bar.button('[data-action=raise]').textContent).toBe(label)
    fireEvent.submit(bar.form())

    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'RAISE', amount: potRaise })
  })

  it('puts the amount back when the box is left empty', () => {
    const bar = renderBar()
    fireEvent.click(bar.button('[data-size=pot]'))
    const potRaise = bar.input().value

    type(bar.input(), '')
    fireEvent.blur(bar.input())

    expect(bar.input().value).toBe(potRaise)
  })
})

describe('keyboard shortcuts', () => {
  it('folds on F and calls on C, in either case', () => {
    const lower = renderBar()
    fireEvent.keyDown(document.body, { key: 'f' })
    expect(lower.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'FOLD' })
    lower.unmount()

    const upper = renderBar()
    fireEvent.keyDown(document.body, { key: 'C' })
    expect(upper.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'CALL' })
  })

  it('checks on C, and ignores F, when checking is free', () => {
    const bar = renderBar({ turn: turn({ toCall: 0 }) })
    fireEvent.keyDown(document.body, { key: 'f' })
    expect(bar.onAct).not.toHaveBeenCalled()
    fireEvent.keyDown(document.body, { key: 'c' })
    expect(bar.onAct).toHaveBeenCalledExactlyOnceWith({ actionId: 7, type: 'CHECK' })
  })

  it('puts the cursor in the amount box on R instead of raising', () => {
    const bar = renderBar()
    const select = vi.spyOn(bar.input(), 'select')
    fireEvent.keyDown(document.body, { key: 'r' })
    expect(document.activeElement).toBe(bar.input())
    expect(select).toHaveBeenCalledOnce()
    expect(bar.onAct).not.toHaveBeenCalled()
  })

  it.each([
    ['Ctrl', { ctrlKey: true }],
    ['Cmd', { metaKey: true }],
    ['Alt', { altKey: true }],
    ['a held key repeating', { repeat: true }],
  ])('ignores a shortcut pressed with %s', (_name, modifier) => {
    const bar = renderBar()
    fireEvent.keyDown(document.body, { key: 'f', ...modifier })
    fireEvent.keyDown(document.body, { key: 'c', ...modifier })
    expect(bar.onAct).not.toHaveBeenCalled()
  })

  it('ignores letters typed into a field', () => {
    const bar = renderBar()
    fireEvent.keyDown(bar.input(), { key: 'f' })
    fireEvent.keyDown(bar.input(), { key: 'c' })
    expect(bar.onAct).not.toHaveBeenCalled()
  })

  it('stops listening once the turn is over and the bar is gone', () => {
    const bar = renderBar()
    bar.unmount()
    fireEvent.keyDown(document.body, { key: 'f' })
    expect(bar.onAct).not.toHaveBeenCalled()
  })
})
