import { useEffect, useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api, describeError } from '../api/client'
import { useAuth, useSession } from '../auth/authContext'
import { useToasts } from '../components/toastContext'
import { formatChips, plural } from '../format'
import {
  BIG_BLIND_OPTIONS,
  DEFAULT_BIG_BLIND,
  DEFAULT_HANDS,
  HAND_OPTIONS,
  blindsLabel,
  buyInFor,
  canAfford,
  shortfall,
} from '../game/stakes'
import { useAction } from '../hooks'
import { roomPath, wantsToStayInLobby } from '../navigation'
import { useRealtime, useSubscription } from '../realtime/realtimeContext'
import type { LeaderboardEntry, RoomSummary, UserProfile, Wallet } from '../types'
import { DailyBonusButton } from '../wallet/DailyBonusButton'
import { useWallet } from '../wallet/useWallet'

const SEAT_OPTIONS = [2, 3, 4, 5, 6]
const LEADERBOARD_SIZE = 10

interface Seat {
  code: string
  name: string
}

export function LobbyPage() {
  const { user } = useSession()
  const { refreshProfile } = useAuth()
  const { epoch } = useRealtime()
  const { notify } = useToasts()
  const navigate = useNavigate()
  const stay = wantsToStayInLobby(useLocation().state)
  const [rooms, setRooms] = useState<RoomSummary[] | null>(null)
  const [leaders, setLeaders] = useState<LeaderboardEntry[] | null>(null)
  const [seat, setSeat] = useState<Seat | null>(null)
  const { busy, run } = useAction()
  const { wallet, claiming, claim } = useWallet()

  // Load on arrival and again after every reconnect, so nothing missed offline lingers.
  useEffect(() => {
    let cancelled = false
    const report = (error: unknown) => {
      if (!cancelled) {
        notify(describeError(error), 'error')
      }
    }
    api
      .currentRoom()
      .then((view) => {
        if (cancelled) {
          return
        }
        if (view !== null && !stay) {
          navigate(roomPath(view.room.code), { replace: true })
        } else {
          setSeat(view === null ? null : { code: view.room.code, name: view.room.name })
        }
      })
      .catch(report)
    api
      .listRooms()
      .then((list) => {
        if (!cancelled) {
          setRooms(list)
        }
      })
      .catch(report)
    api
      .leaderboard(LEADERBOARD_SIZE)
      .then((list) => {
        if (!cancelled) {
          setLeaders(list)
        }
      })
      .catch(report)
    refreshProfile().catch(() => undefined)
    return () => {
      cancelled = true
    }
  }, [epoch, stay, navigate, notify, refreshProfile])

  useSubscription<RoomSummary[]>('/topic/lobby', setRooms)

  function join(code: string) {
    run(async () => {
      await api.joinRoom(code)
      navigate(roomPath(code))
    })
  }

  return (
    <div className="lobby">
      {seat !== null && (
        <div className="banner" role="status">
          <span>
            You are seated at <strong>{seat.name}</strong>.
          </span>
          <Link className="btn btn-primary" to={roomPath(seat.code)}>
            Return to table
          </Link>
        </div>
      )}

      <section className="panel lobby-rooms" aria-labelledby="rooms-title">
        <div className="panel-head">
          <h1 id="rooms-title">Open tables</h1>
          <JoinByCode />
        </div>
        <RoomList rooms={rooms} seatedCode={seat?.code ?? null} busy={busy} onJoin={join} />
      </section>

      <aside className="lobby-side">
        <MyStats user={user} wallet={wallet} claiming={claiming} onClaim={claim} />
        <CreateRoomForm
          defaultName={`${user.username}'s table`}
          chips={user.chips}
          seated={seat !== null}
        />
        <Leaderboard entries={leaders} myUserId={user.id} />
      </aside>
    </div>
  )
}

function RoomList({
  rooms,
  seatedCode,
  busy,
  onJoin,
}: {
  rooms: RoomSummary[] | null
  seatedCode: string | null
  busy: boolean
  onJoin: (code: string) => void
}) {
  if (rooms === null) {
    return <p className="muted">Loading tables…</p>
  }
  if (rooms.length === 0) {
    return <p className="empty">No tables are open yet. Create one and add a bot to play right away.</p>
  }
  return (
    <ul className="room-list">
      {rooms.map((room) => {
        const full = room.players >= room.maxPlayers
        const inProgress = room.status !== 'WAITING'
        return (
          <li key={room.code} className="room-row">
            <div className="room-row-main">
              <span className="room-row-name">{room.name}</span>
              <span className="muted">
                Host {room.hostName || '—'} · blinds {blindsLabel(room.bigBlind)} ·{' '}
                {plural(room.totalHands, 'hand')} · code {room.code}
              </span>
            </div>
            <span className={`pill ${inProgress ? 'pill-live' : 'pill-open'}`}>
              {inProgress ? 'In progress' : 'Waiting'}
            </span>
            <span className="room-row-seats" aria-label={`${room.players} of ${room.maxPlayers} seats taken`}>
              {room.players}/{room.maxPlayers}
            </span>
            {seatedCode === room.code ? (
              <Link className="btn" to={roomPath(room.code)}>
                Return
              </Link>
            ) : inProgress || full ? (
              <Link className="btn btn-quiet" to={roomPath(room.code)}>
                Watch
              </Link>
            ) : (
              <button
                type="button"
                className="btn btn-primary"
                disabled={busy || seatedCode !== null}
                onClick={() => onJoin(room.code)}
              >
                Join
              </button>
            )}
          </li>
        )
      })}
    </ul>
  )
}

function JoinByCode() {
  const navigate = useNavigate()
  const [code, setCode] = useState('')

  function submit(event: FormEvent) {
    event.preventDefault()
    navigate(roomPath(code.trim().toUpperCase()))
  }

  return (
    <form className="code-form" onSubmit={submit}>
      <label className="visually-hidden" htmlFor="room-code">
        Room code
      </label>
      <input
        id="room-code"
        value={code}
        onChange={(event) => setCode(event.target.value)}
        placeholder="Room code"
        pattern="[A-Za-z0-9]{6}"
        title="Room codes are six letters or digits"
        maxLength={6}
        autoCapitalize="characters"
        spellCheck={false}
        required
      />
      <button type="submit" className="btn">
        Open
      </button>
    </form>
  )
}

function MyStats({
  user,
  wallet,
  claiming,
  onClaim,
}: {
  user: UserProfile
  wallet: Wallet | null
  claiming: boolean
  onClaim: () => void
}) {
  const winRate = user.gamesPlayed === 0 ? null : Math.round((user.gamesWon / user.gamesPlayed) * 100)
  return (
    <section className="panel" aria-labelledby="stats-title">
      <div className="panel-head">
        <h2 id="stats-title">Your record</h2>
        <Link className="link" to="/history">
          Match history
        </Link>
      </div>
      <div className="chips-row">
        <p className="chips-total">
          <span className="chip-icon" aria-hidden="true" />
          <strong>{formatChips(user.chips)}</strong>
          <span className="muted small">chips</span>
        </p>
        <Link className="link small" to="/wallet">
          Wallet
        </Link>
      </div>
      <DailyBonusButton wallet={wallet} claiming={claiming} onClaim={onClaim} />
      <dl className="stats">
        <div>
          <dt>Rating</dt>
          <dd>{user.rating}</dd>
        </div>
        <div>
          <dt>Rank</dt>
          <dd>{user.rank === null ? '—' : `#${user.rank}`}</dd>
        </div>
        <div>
          <dt>Matches</dt>
          <dd>{user.gamesPlayed}</dd>
        </div>
        <div>
          <dt>Wins</dt>
          <dd>
            {user.gamesWon}
            {winRate !== null && <small> ({winRate}%)</small>}
          </dd>
        </div>
      </dl>
    </section>
  )
}

function CreateRoomForm({
  defaultName,
  chips,
  seated,
}: {
  defaultName: string
  /** The player's wallet balance, to check the table is one they can afford to sit at. */
  chips: number
  seated: boolean
}) {
  const navigate = useNavigate()
  const { busy, run } = useAction()
  const [name, setName] = useState(defaultName)
  const [maxPlayers, setMaxPlayers] = useState(4)
  const [totalHands, setTotalHands] = useState(DEFAULT_HANDS)
  const [bigBlind, setBigBlind] = useState(DEFAULT_BIG_BLIND)
  const buyIn = buyInFor(bigBlind)
  const affordable = canAfford(chips, buyIn)

  function submit(event: FormEvent) {
    event.preventDefault()
    run(async () => {
      const view = await api.createRoom({ name: name.trim(), maxPlayers, totalHands, bigBlind })
      navigate(roomPath(view.room.code))
    })
  }

  return (
    <section className="panel" aria-labelledby="create-title">
      <h2 id="create-title">Create a table</h2>
      <form className="create-form" onSubmit={submit}>
        <label className="field">
          <span>Name</span>
          <input
            value={name}
            onChange={(event) => setName(event.target.value)}
            maxLength={30}
            required
          />
        </label>
        <div className="field-row">
          <label className="field">
            <span>Seats</span>
            <select name="seats" value={maxPlayers} onChange={(event) => setMaxPlayers(Number(event.target.value))}>
              {SEAT_OPTIONS.map((seats) => (
                <option key={seats} value={seats}>
                  {seats}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span>Hands</span>
            <select name="hands" value={totalHands} onChange={(event) => setTotalHands(Number(event.target.value))}>
              {HAND_OPTIONS.map((hands) => (
                <option key={hands} value={hands}>
                  {hands}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span>Blinds</span>
            <select name="blinds" value={bigBlind} onChange={(event) => setBigBlind(Number(event.target.value))}>
              {BIG_BLIND_OPTIONS.map((option) => (
                <option key={option} value={option}>
                  {blindsLabel(option)}
                </option>
              ))}
            </select>
          </label>
        </div>
        <p className="buy-in-line" aria-live="polite">
          Buy-in <strong className="buy-in-amount">{formatChips(buyIn)}</strong> chips (50 big
          blinds). It is your stack; what is left comes back when the match ends.
        </p>
        {!affordable && (
          <p className="form-error" role="alert">
            You have {formatChips(chips)} chips, {formatChips(shortfall(chips, buyIn))} short of
            this buy-in. Pick smaller blinds, or claim your daily bonus.
          </p>
        )}
        <button
          type="submit"
          className="btn btn-primary btn-block"
          disabled={busy || seated || !affordable}
        >
          {busy ? 'Creating…' : 'Create table'}
        </button>
        {seated && <p className="muted small">Leave your current table to open a new one.</p>}
      </form>
    </section>
  )
}

function Leaderboard({ entries, myUserId }: { entries: LeaderboardEntry[] | null; myUserId: number }) {
  return (
    <section className="panel" aria-labelledby="leaders-title">
      <h2 id="leaders-title">Leaderboard</h2>
      {entries === null ? (
        <p className="muted">Loading…</p>
      ) : entries.length === 0 ? (
        <p className="empty">Nobody is ranked yet. Finish a match to claim the top spot.</p>
      ) : (
        <ol className="leaders">
          {entries.map((entry) => (
            <li key={entry.userId} className={entry.userId === myUserId ? 'is-me' : undefined}>
              <span className="leaders-rank">{entry.rank}</span>
              <span className="leaders-name">{entry.username}</span>
              <span className="muted small">
                {entry.gamesWon}/{entry.gamesPlayed} won
              </span>
              <span className="rating">{entry.rating}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  )
}
