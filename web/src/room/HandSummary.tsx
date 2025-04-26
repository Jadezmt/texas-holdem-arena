import { CardFace } from '../components/CardFace'
import { deltaTone, formatChips, signedChips } from '../format'
import { cardId, includesCard } from '../game/cards'
import { handRankLabel } from '../game/hands'
import { joinNames, potName } from '../game/pots'
import type { HandEntry, HandResult } from '../types'

function entryNote(entry: HandEntry): string {
  if (entry.folded) {
    return 'Folded'
  }
  if (entry.handRank !== null) {
    return handRankLabel(entry.handRank)
  }
  return entry.winner ? 'Everyone else folded' : 'Not shown'
}

/**
 * One finished hand in full: the board, how each pot was split, and every seat's cards and
 * result. Used under the live table at showdown and, with the board, in match history.
 */
export function HandSummary({
  result,
  myPlayerId,
  showBoard = false,
}: {
  result: HandResult
  myPlayerId: string | null
  /** The live table already shows the board; history has to draw it. */
  showBoard?: boolean
}) {
  const names = new Map(result.entries.map((entry) => [entry.playerId, entry.name]))
  const best = result.entries.find((entry) => entry.winner && entry.bestCards !== null)?.bestCards

  return (
    <div className="hand-summary">
      {showBoard &&
        (result.board.length > 0 ? (
          <ul className="summary-board" aria-label="Community cards">
            {result.board.map((card) => (
              <li key={cardId(card)}>
                <CardFace
                  card={card}
                  size="sm"
                  mark={includesCard(best, card) ? 'win' : undefined}
                  dim={best !== undefined && !includesCard(best, card)}
                />
              </li>
            ))}
          </ul>
        ) : (
          <p className="muted small">The hand ended before the flop.</p>
        ))}
      <ul className="summary-pots">
        {result.pots.map((pot, index) => (
          <li key={index}>
            <span className="muted">{potName(index, result.pots.length)}</span>{' '}
            <strong className="pot-amount">{formatChips(pot.amount)}</strong>
            <span className="muted"> to </span>
            {joinNames(pot.winnerIds.map((id) => names.get(id) ?? 'a player'))}
            {pot.winnerIds.length > 1 && <span className="muted"> (split)</span>}
          </li>
        ))}
      </ul>
      <ol className="summary-rows">
        {result.entries.map((entry) => (
          <li
            key={entry.playerId}
            className={[
              'summary-row',
              entry.winner ? 'is-winner' : '',
              entry.folded ? 'is-folded' : '',
              entry.playerId === myPlayerId ? 'is-me' : '',
            ].join(' ')}
          >
            <div className="summary-who">
              <span className="summary-name">
                {entry.name}
                {entry.playerId === myPlayerId && <span className="tag tag-me">You</span>}
                {entry.winner && <span className="tag tag-win">Winner</span>}
              </span>
              <span className="summary-rank">{entryNote(entry)}</span>
            </div>
            {entry.shown && entry.cards !== null ? (
              <ul className="summary-cards" aria-label={`${entry.name}'s hole cards`}>
                {entry.cards.map((card) => (
                  <li key={cardId(card)}>
                    <CardFace
                      card={card}
                      size="xs"
                      mark={entry.winner && includesCard(entry.bestCards, card) ? 'win' : undefined}
                    />
                  </li>
                ))}
              </ul>
            ) : (
              <span className="summary-hidden muted">No cards shown</span>
            )}
            <span
              className={`summary-chips ${deltaTone(entry.chips)}`}
              aria-label={`${signedChips(entry.chips)} chips`}
            >
              {signedChips(entry.chips)}
            </span>
          </li>
        ))}
      </ol>
    </div>
  )
}
