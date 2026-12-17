import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api, describeError } from '../api/client'
import { useSession } from '../auth/authContext'
import { useToasts } from '../components/toastContext'
import { deltaTone, formatDateTime, ordinal, plural, signed, signedChips } from '../format'
import { playerIdOfUser } from '../game/cards'
import { blindsLabel } from '../game/stakes'
import { STAY_IN_LOBBY } from '../navigation'
import { Results } from '../room/Results'
import { HandSummary } from '../room/HandSummary'
import type { MatchDetail, MatchSummary, PageResponse } from '../types'

const PAGE_SIZE = 10

export function HistoryPage() {
  const { user } = useSession()
  const { notify } = useToasts()
  const [page, setPage] = useState(0)
  const [result, setResult] = useState<PageResponse<MatchSummary> | null>(null)
  const [openId, setOpenId] = useState<number | null>(null)
  const [details, setDetails] = useState<Record<number, MatchDetail>>({})

  useEffect(() => {
    let cancelled = false
    api
      .matches(page, PAGE_SIZE)
      .then((response) => {
        if (!cancelled) {
          setResult(response)
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          notify(describeError(error), 'error')
        }
      })
    return () => {
      cancelled = true
    }
  }, [page, notify])

  function toggle(matchId: number) {
    if (openId === matchId) {
      setOpenId(null)
      return
    }
    setOpenId(matchId)
    if (details[matchId] === undefined) {
      api
        .match(matchId)
        .then((detail) => setDetails((current) => ({ ...current, [matchId]: detail })))
        .catch((error: unknown) => notify(describeError(error), 'error'))
    }
  }

  return (
    <section className="panel history" aria-labelledby="history-title">
      <div className="panel-head">
        <h1 id="history-title">Match history</h1>
        <Link className="link" to="/" state={STAY_IN_LOBBY}>
          Back to lobby
        </Link>
      </div>

      {result === null ? (
        <p className="muted">Loading matches…</p>
      ) : result.content.length === 0 ? (
        <p className="empty">You have not finished a match yet.</p>
      ) : (
        <>
          <ul className="history-list">
            {result.content.map((match) => (
              <HistoryRow
                key={match.matchId}
                match={match}
                open={openId === match.matchId}
                detail={details[match.matchId] ?? null}
                myUserId={user.id}
                onToggle={() => toggle(match.matchId)}
              />
            ))}
          </ul>
          <nav className="pager" aria-label="Pages">
            <button
              type="button"
              className="btn"
              disabled={page === 0}
              onClick={() => setPage(page - 1)}
            >
              Newer
            </button>
            <span className="muted">
              Page {result.page + 1} of {Math.max(1, result.totalPages)}
            </span>
            <button
              type="button"
              className="btn"
              disabled={page + 1 >= result.totalPages}
              onClick={() => setPage(page + 1)}
            >
              Older
            </button>
          </nav>
        </>
      )}
    </section>
  )
}

/** The stakes line of a match row. Matches from before Hold'em had an ante and rounds. */
function matchStakes(match: MatchSummary): string {
  if (match.variant === 'THREE_CARD') {
    return `three-card game · ${plural(match.hands, 'round')}`
  }
  return `blinds ${blindsLabel(match.bigBlind)} · ${plural(match.hands, 'hand')}`
}

interface HistoryRowProps {
  match: MatchSummary
  open: boolean
  detail: MatchDetail | null
  myUserId: number
  onToggle: () => void
}

function HistoryRow({ match, open, detail, myUserId, onToggle }: HistoryRowProps) {
  const panelId = `match-${match.matchId}`
  const delta =
    match.ratingBefore === null || match.ratingAfter === null
      ? null
      : match.ratingAfter - match.ratingBefore

  return (
    <li className="history-row">
      <button
        type="button"
        className="history-toggle"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={onToggle}
      >
        <span className={match.placement === 1 ? 'place place-first' : 'place'}>
          {ordinal(match.placement)}
          <small> of {match.playerCount}</small>
        </span>
        <span className="history-main">
          <strong>{match.roomName}</strong>
          <span className="muted small">
            {formatDateTime(match.finishedAt)} · {matchStakes(match)}
          </span>
        </span>
        <span
          className={`history-chips ${deltaTone(match.netChips)}`}
          aria-label={`${signedChips(match.netChips)} chips`}
        >
          {signedChips(match.netChips)}
          <small> chips</small>
        </span>
        <span
          className={`history-rating ${delta === null ? 'muted' : deltaTone(delta)}`}
          aria-label={delta === null ? 'Rating unchanged' : `Rating ${signed(delta)}`}
        >
          {delta === null ? '—' : signed(delta)}
        </span>
        <span className="history-chevron" aria-hidden="true">
          {open ? '▾' : '▸'}
        </span>
      </button>
      {open && (
        <div id={panelId} className="history-detail">
          {detail === null ? (
            <p className="muted">Loading match…</p>
          ) : (
            <>
              <Results
                lines={detail.participants}
                isMe={(participant) => participant.userId === myUserId}
                keyOf={(participant) => `${participant.placement}-${participant.name}`}
              />
              {detail.variant === 'THREE_CARD' ? (
                <p className="muted small history-note">
                  This match was played before the game became Texas Hold'em, so its hand-by-hand
                  log is not available.
                </p>
              ) : detail.handLog.length === 0 ? (
                <p className="muted small history-note">No hands were recorded for this match.</p>
              ) : (
                detail.handLog.map((hand) => (
                  <section key={hand.handNumber} className="history-round">
                    <h3>Hand {hand.handNumber}</h3>
                    <HandSummary result={hand} myPlayerId={playerIdOfUser(myUserId)} showBoard />
                  </section>
                ))
              )}
            </>
          )}
        </div>
      )}
    </li>
  )
}
