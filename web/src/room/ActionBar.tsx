import { useEffect, useRef, useState, type FormEvent } from 'react'
import { formatChips } from '../format'
import {
  callLabel,
  callRequest,
  clampRaise,
  foldRequest,
  isAllInRaise,
  onlyAllInLeft,
  quickSizes,
  raiseLabel,
  raiseRequest,
  type BetContext,
} from '../game/betting'
import { useSubscription } from '../realtime/realtimeContext'
import type { ActionRequest, ErrorMessage, TurnOptions } from '../types'

/** If the server neither advances the game nor rejects the action, let the player retry. */
const RESEND_AFTER_MS = 4000

interface ActionBarProps {
  turn: TurnOptions
  context: BetContext
  /** The viewer's chips behind. */
  stack: number
  connected: boolean
  /** Sends the action; returns false if the socket was down and nothing was sent. */
  onAct: (request: ActionRequest) => boolean
}

/**
 * The viewer's controls on their turn. Mount it keyed by `turn.actionId`: every new decision
 * then starts with fresh sizing and with the buttons enabled again.
 */
export function ActionBar({ turn, context, stack, connected, onAct }: ActionBarProps) {
  const [amount, setAmount] = useState(turn.minRaiseTo)
  const [draft, setDraft] = useState(String(turn.minRaiseTo))
  const [sent, setSent] = useState(false)
  const amountInput = useRef<HTMLInputElement>(null)

  // Once an action is on its way the buttons stay off until the next snapshot remounts this
  // bar, so a double click can never act twice. A rejection, or silence, turns them back on.
  useSubscription<ErrorMessage>('/user/queue/errors', () => setSent(false))
  useEffect(() => {
    if (!sent) {
      return
    }
    const timer = window.setTimeout(() => setSent(false), RESEND_AFTER_MS)
    return () => window.clearTimeout(timer)
  }, [sent])

  const disabled = sent || !connected
  const canFold = turn.toCall > 0
  const allInOnly = onlyAllInLeft(turn)
  const sizes = quickSizes(turn, context)

  function act(request: ActionRequest) {
    if (disabled) {
      return
    }
    if (onAct(request)) {
      setSent(true)
    }
  }

  function choose(next: number) {
    const clamped = clampRaise(next, turn)
    setAmount(clamped)
    setDraft(String(clamped))
  }

  function submitRaise(event: FormEvent) {
    event.preventDefault()
    if (!turn.canRaise || allInOnly) {
      return
    }
    // Whatever was typed is clamped first, so the button always sends what it shows.
    const clamped = typedAmount()
    choose(clamped)
    act(raiseRequest(turn, clamped))
  }

  /** The amount in the box, or the amount on the button while the box is empty. */
  function typedAmount() {
    const typed = Number(draft)
    return draft.trim() !== '' && Number.isFinite(typed) ? clampRaise(typed, turn) : amount
  }

  // Latest handlers for the keyboard listener, which is attached once per decision.
  const shortcuts = useRef({ fold: () => {}, call: () => {}, raise: () => {} })
  useEffect(() => {
    shortcuts.current = {
      fold: () => {
        if (canFold) {
          act(foldRequest(turn))
        }
      },
      call: () => act(callRequest(turn)),
      raise: () => {
        amountInput.current?.focus()
        amountInput.current?.select()
      },
    }
  })
  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.ctrlKey || event.metaKey || event.altKey || event.repeat) {
        return
      }
      const target = event.target
      if (
        target instanceof HTMLElement &&
        (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName))
      ) {
        return
      }
      const key = event.key.toLowerCase()
      if (key === 'f') {
        shortcuts.current.fold()
      } else if (key === 'c') {
        shortcuts.current.call()
      } else if (key === 'r') {
        event.preventDefault()
        shortcuts.current.raise()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const sizing = turn.canRaise && !allInOnly

  return (
    <form className="action-bar" aria-label="Your move" onSubmit={submitRaise}>
      {sizing && (
        <div className="raise-row">
          <div className="raise-sizes" role="group" aria-label="Bet sizes">
            {sizes.map((size) => (
              <button
                key={size.key}
                type="button"
                className={size.amount === amount ? 'btn btn-small is-active' : 'btn btn-small'}
                data-size={size.key}
                disabled={disabled}
                onClick={() => choose(size.amount)}
              >
                {size.label}
              </button>
            ))}
          </div>
          <label className="visually-hidden" htmlFor="raise-slider">
            Raise amount
          </label>
          <input
            id="raise-slider"
            className="raise-slider"
            type="range"
            min={turn.minRaiseTo}
            max={turn.maxRaiseTo}
            step={1}
            value={amount}
            disabled={disabled}
            onChange={(event) => choose(Number(event.target.value))}
            aria-valuetext={`${formatChips(amount)} chips`}
          />
          <label className="visually-hidden" htmlFor="raise-input">
            Raise to, in chips ({formatChips(turn.minRaiseTo)} to {formatChips(turn.maxRaiseTo)})
          </label>
          <input
            id="raise-input"
            ref={amountInput}
            className="raise-input"
            type="number"
            inputMode="numeric"
            min={turn.minRaiseTo}
            max={turn.maxRaiseTo}
            step={1}
            value={draft}
            disabled={disabled}
            onChange={(event) => {
              setDraft(event.target.value)
              const typed = Number(event.target.value)
              if (event.target.value !== '' && Number.isFinite(typed)) {
                setAmount(clampRaise(typed, turn))
              }
            }}
            onBlur={() => choose(typedAmount())}
          />
        </div>
      )}
      <div className="action-main">
        {canFold && (
          <button
            type="button"
            className="btn btn-action btn-fold"
            data-action="fold"
            disabled={disabled}
            onClick={() => act(foldRequest(turn))}
          >
            Fold <kbd aria-hidden="true">F</kbd>
          </button>
        )}
        <button
          type="button"
          className="btn btn-action btn-call"
          data-action={turn.toCall === 0 ? 'check' : 'call'}
          disabled={disabled}
          onClick={() => act(callRequest(turn))}
        >
          {callLabel(turn, stack)} <kbd aria-hidden="true">C</kbd>
        </button>
        {sizing && (
          <button
            type="submit"
            className={
              isAllInRaise(amount, turn)
                ? 'btn btn-action btn-raise is-all-in'
                : 'btn btn-action btn-raise'
            }
            data-action="raise"
            disabled={disabled}
          >
            {raiseLabel(amount, turn, context.currentBet)} <kbd aria-hidden="true">R</kbd>
          </button>
        )}
        {turn.canRaise && allInOnly && (
          <button
            type="button"
            className="btn btn-action btn-raise is-all-in"
            data-action="raise"
            disabled={disabled}
            onClick={() => act(raiseRequest(turn, turn.maxRaiseTo))}
          >
            {raiseLabel(turn.maxRaiseTo, turn, context.currentBet)}
          </button>
        )}
      </div>
      {!connected && (
        <p className="muted small" role="status">
          Reconnecting… you can act as soon as the connection is back.
        </p>
      )}
    </form>
  )
}
