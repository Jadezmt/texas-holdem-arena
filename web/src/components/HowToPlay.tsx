import { useRef } from 'react'
import { cardId } from '../game/cards'
import { HAND_RANKS } from '../game/hands'
import { BUY_IN_BIG_BLINDS } from '../game/stakes'
import { CardFace } from './CardFace'

/** A header button that opens the rules in a dialog, reachable from every screen. */
export function HowToPlay() {
  const dialog = useRef<HTMLDialogElement>(null)

  return (
    <>
      <button
        type="button"
        className="btn btn-quiet how-to-play-button"
        aria-haspopup="dialog"
        onClick={() => dialog.current?.showModal()}
      >
        How to play
      </button>
      <dialog
        ref={dialog}
        className="rules"
        aria-labelledby="rules-title"
        // A click on the dimmed backdrop lands on the dialog element itself.
        onClick={(event) => {
          if (event.target === event.currentTarget) {
            event.currentTarget.close()
          }
        }}
      >
        <div className="rules-body">
          <h2 id="rules-title">How to play Texas Hold'em</h2>
          <ol className="rules-list">
            <li>
              Everyone gets two private <strong>hole cards</strong>. Five{' '}
              <strong>community cards</strong> are dealt face up in stages: three (the flop), one
              (the turn), one (the river). Your hand is the best five cards out of those seven.
            </li>
            <li>
              Two seats post the <strong>blinds</strong> before the deal, the small blind and the
              big blind after the dealer button, which moves one seat every hand.
            </li>
            <li>
              There is a round of betting before the flop and after each stage. On your turn you{' '}
              <strong>fold</strong> (give up the hand), <strong>check</strong> (pass, when there is
              nothing to call), <strong>call</strong> (match the bet) or <strong>raise</strong>. It
              is no-limit: you can bet any amount up to everything you have, which is{' '}
              <strong>all-in</strong>.
            </li>
            <li>
              If everyone else folds, you take the pot without showing. Otherwise the remaining
              players show their cards and the best hand wins; equal hands split the pot. A player
              who is all-in can only win as much from each opponent as they put in themselves, and
              the rest goes into a side pot.
            </li>
            <li>
              Each turn is on a clock. If it runs out you check when that is free, otherwise you
              fold.
            </li>
            <li>
              The <strong>buy-in</strong> is {BUY_IN_BIG_BLINDS} big blinds. It leaves your wallet
              when the match starts and becomes your stack. When the match ends, after the set
              number of hands or when one player has all the chips, whatever is left of your stack
              goes back to your wallet.
            </li>
          </ol>
          <h3 className="rules-subtitle">Hands, best first</h3>
          <ol className="rank-chart">
            {HAND_RANKS.map((info) => (
              <li key={info.rank}>
                <span className="rank-chart-text">
                  <strong>{info.label}</strong>
                  <span className="muted small">{info.description}</span>
                </span>
                <span className="rank-chart-cards" aria-hidden="true">
                  {info.example.map((card) => (
                    <CardFace key={cardId(card)} card={card} size="xs" />
                  ))}
                </span>
              </li>
            ))}
          </ol>
          <form method="dialog" className="rules-actions">
            <button type="submit" className="btn btn-primary">
              Got it
            </button>
          </form>
        </div>
      </dialog>
    </>
  )
}
