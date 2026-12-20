import { useCallback, useEffect, useReducer, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { ApiError, api, describeError } from '../api/client'
import { useAuth, useSession } from '../auth/authContext'
import { useToasts } from '../components/toastContext'
import { formatChips, formatCountdown } from '../format'
import { streetLabel } from '../game/betting'
import { blindsLabel, canAfford, shortfall } from '../game/stakes'
import { useAction, useNow } from '../hooks'
import { STAY_IN_LOBBY } from '../navigation'
import { useRealtime, useSubscription } from '../realtime/realtimeContext'
import { ActionBar } from '../room/ActionBar'
import { ChatPanel } from '../room/ChatPanel'
import { HandSummary } from '../room/HandSummary'
import { PokerTable } from '../room/PokerTable'
import { Results } from '../room/Results'
import {
  currentHand,
  initialRoomState,
  remainingMs,
  roomReducer,
  type RoomState,
} from '../state/roomState'
import type {
  ActionRequest,
  ChatMessage,
  HandView,
  PlayerView,
  RoomSnapshot,
  RoomStatus,
} from '../types'
import { TableSounds } from '../sound/TableSounds'

const CHAT_HISTORY = 100
const URGENT_MS = 5000
/** How long to wait for a hand to arrive on its own before asking for it. */
const HAND_RECOVERY_DELAY_MS = 400

export function RoomPage() {
  const code = (useParams().code ?? '').toUpperCase()
  // Keyed so that moving between rooms starts from a clean slate.
  return <RoomScreen key={code} code={code} />
}

function RoomScreen({ code }: { code: string }) {
  const { user } = useSession()
  const { refreshProfile } = useAuth()
  const { epoch, status: connection, publish } = useRealtime()
  const { notify } = useToasts()
  const navigate = useNavigate()
  const [state, dispatch] = useReducer(roomReducer, initialRoomState)
  const [chat, setChat] = useState<ChatMessage[]>([])
  const { busy, run } = useAction()

  const room = state.room
  const hand = currentHand(state)
  const me = room?.players.find((player) => player.userId === user.id) ?? null
  const myPlayerId = me?.playerId ?? null
  const connected = connection === 'connected'

  const load = useCallback(async () => {
    const view = await api.getRoom(code)
    dispatch({ type: 'view', view, receivedAt: Date.now() })
  }, [code])

  // Read the room on arrival and after every reconnect: the REST view is the full truth,
  // so whatever was missed while the socket was down no longer matters.
  useEffect(() => {
    let cancelled = false
    load().catch((error: unknown) => {
      if (cancelled) {
        return
      }
      if (error instanceof ApiError && error.status === 404) {
        notify('That table has closed.', 'info')
        navigate('/', { replace: true, state: STAY_IN_LOBBY })
      } else {
        notify(describeError(error), 'error')
      }
    })
    return () => {
      cancelled = true
    }
  }, [load, epoch, navigate, notify])

  useSubscription<RoomSnapshot>(`/topic/rooms/${code}`, (snapshot) =>
    dispatch({ type: 'snapshot', snapshot, receivedAt: Date.now() }),
  )
  useSubscription<HandView>('/user/queue/hand', (incoming) => {
    if (incoming.roomCode === code) {
      dispatch({ type: 'hand', hand: incoming })
    }
  })
  useSubscription<ChatMessage>(`/topic/rooms/${code}/chat`, (message) =>
    setChat((current) => [...current, message].slice(-CHAT_HISTORY)),
  )

  const closed = room?.closed ?? false
  useEffect(() => {
    if (closed) {
      notify('That table has closed.', 'info')
      navigate('/', { replace: true, state: STAY_IN_LOBBY })
    }
  }, [closed, navigate, notify])

  // We were dealt into the hand on screen, but our hole cards have not arrived: fetch them.
  const missingHand = me !== null && me.inHand && room?.status === 'PLAYING' && hand === null
  const handNumber = room?.handNumber ?? 0
  useEffect(() => {
    if (!missingHand) {
      return
    }
    const timer = window.setTimeout(() => {
      load().catch(() => undefined)
    }, HAND_RECOVERY_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [missingHand, handNumber, load])

  // A match just ended: the profile (rating, record, chips) shown in the header is now stale.
  const status = room?.status ?? null
  const previousStatus = useRef<RoomStatus | null>(null)
  useEffect(() => {
    if (previousStatus.current !== null && previousStatus.current !== 'WAITING' && status === 'WAITING') {
      refreshProfile().catch(() => undefined)
    }
    previousStatus.current = status
  }, [status, refreshProfile])

  if (room === null) {
    return (
      <p className="splash" role="status">
        Finding table {code}…
      </p>
    )
  }

  const isHost = myPlayerId !== null && room.hostPlayerId === myPlayerId
  const waiting = room.status === 'WAITING'
  const joinable = me === null && waiting && room.players.length < room.maxPlayers

  const act = (request: () => Promise<unknown>) =>
    run(async () => {
      await request()
    })

  function leave() {
    const midMatch = !waiting
    if (
      midMatch &&
      !window.confirm(
        'Leave the match? Your hand is folded and the server checks or folds for you from now on. ' +
          'Whatever is left of your stack is paid out when the match ends.',
      )
    ) {
      return
    }
    run(async () => {
      await api.leaveRoom(code)
      navigate('/', { state: STAY_IN_LOBBY })
    })
  }

  function join() {
    run(async () => {
      const view = await api.joinRoom(code)
      dispatch({ type: 'view', view, receivedAt: Date.now() })
    })
  }

  function send(destination: string, body: unknown): boolean {
    const sent = publish(destination, body)
    if (!sent) {
      notify('Not connected. Trying to reconnect…', 'error')
    }
    return sent
  }

  function copyInvite() {
    navigator.clipboard
      .writeText(window.location.href)
      .then(() => notify('Invite link copied.', 'success'))
      .catch(() => notify(`Share this code: ${room?.code ?? code}`, 'info'))
  }

  const myTurn =
    room.status === 'PLAYING' && me !== null && room.turn !== null && room.turn.playerId === me.playerId
      ? room.turn
      : null

  return (
    <div className="room">
      <TableSounds state={state} myPlayerId={myPlayerId} />
      <header className="room-head">
        <div>
          <h1>{room.name}</h1>
          <p className="muted">
            Code <strong className="room-code">{room.code}</strong> · {room.players.length}/
            {room.maxPlayers} seats
            {me === null && <span className="tag">Watching</span>}
          </p>
          <p className="muted room-stakes">
            Blinds <strong>{blindsLabel(room.bigBlind)}</strong> · Buy-in{' '}
            <strong>{formatChips(room.buyIn)}</strong> · <strong>{room.totalHands}</strong> hands
          </p>
        </div>
        <div className="room-head-actions">
          <button type="button" className="btn btn-quiet" onClick={copyInvite}>
            Copy invite link
          </button>
          {joinable && (
            <button type="button" className="btn btn-primary" disabled={busy} onClick={join}>
              Take a seat
            </button>
          )}
          {me !== null ? (
            <button type="button" className="btn btn-danger" disabled={busy} onClick={leave}>
              Leave table
            </button>
          ) : (
            <Link className="btn" to="/" state={STAY_IN_LOBBY}>
              Back to lobby
            </Link>
          )}
        </div>
      </header>

      <div className="room-body">
        <section className="table" aria-label="Table">
          <PhaseBar room={room} state={state} />
          <PokerTable
            state={state}
            room={room}
            hand={hand}
            myPlayerId={myPlayerId}
            canManage={isHost && waiting}
            busy={busy}
            onAddBot={() => act(() => api.addBot(code))}
            onRemoveBot={(playerId) => act(() => api.removeBot(code, playerId))}
          >
            <WaitingStage
              room={room}
              myChips={user.chips}
              seated={me !== null}
              isHost={isHost}
              busy={busy}
              onStart={() => act(() => api.startMatch(code))}
            />
          </PokerTable>
          <div className="dock">
            {myTurn !== null && me !== null ? (
              <ActionBar
                // Keyed by decision: fresh sizing and live buttons for every new turn.
                key={myTurn.actionId}
                turn={myTurn}
                context={{ pot: room.pot, currentBet: room.currentBet, myBet: me.bet }}
                stack={me.stack}
                connected={connected}
                onAct={(request: ActionRequest) => send(`/app/rooms/${code}/action`, request)}
              />
            ) : (
              <Dock room={room} me={me} hand={hand} myUserId={user.id} />
            )}
          </div>
        </section>

        <ChatPanel
          messages={chat}
          myPlayerId={myPlayerId}
          canSend={me !== null && connected}
          onSend={(text) => send(`/app/rooms/${code}/chat`, { text })}
        />
      </div>
    </div>
  )
}

/** What sits under the table when it is not the viewer's turn. */
function Dock({
  room,
  me,
  hand,
  myUserId,
}: {
  room: RoomSnapshot
  me: PlayerView | null
  hand: HandView | null
  myUserId: number
}) {
  if (room.status === 'SHOWDOWN' && room.showdown !== null) {
    return <HandSummary result={room.showdown} myPlayerId={me?.playerId ?? null} />
  }
  if (room.status === 'WAITING') {
    if (room.finalStandings === null) {
      return null
    }
    return (
      <section className="final-standings" aria-labelledby="results-title">
        <h2 id="results-title">Final standings</h2>
        <Results
          lines={room.finalStandings}
          isMe={(standing) => standing.userId === myUserId}
          keyOf={(standing) => standing.playerId}
        />
      </section>
    )
  }
  return (
    <p className="dock-note" role="status">
      {dockNote(room, me, hand)}
    </p>
  )
}

function dockNote(room: RoomSnapshot, me: PlayerView | null, hand: HandView | null): string {
  if (room.turn === null) {
    return 'No more betting: the rest of the board is being dealt.'
  }
  const actor = room.players.find((player) => player.playerId === room.turn?.playerId)
  const waitingFor = actor === undefined ? 'Waiting for the next move.' : `Waiting for ${actor.name}.`
  if (me === null) {
    return waitingFor
  }
  if (!me.inHand) {
    return me.stack === 0
      ? `You are out of chips. ${waitingFor}`
      : `You are not in this hand. ${waitingFor}`
  }
  if (me.folded) {
    return `You folded. ${waitingFor}`
  }
  if (me.allIn) {
    return `You are all-in. ${waitingFor}`
  }
  if (hand === null) {
    return 'Dealing your cards…'
  }
  return waitingFor
}

/** What is happening right now, and how long it will last. */
function PhaseBar({ room, state }: { room: RoomSnapshot; state: RoomState }) {
  let message: string
  const handOf = `Hand ${room.handNumber} of ${room.totalHands}`
  if (room.status === 'PLAYING') {
    message = room.street === null ? handOf : `${handOf} · ${streetLabel(room.street)}`
  } else if (room.status === 'SHOWDOWN') {
    message = `${handOf} · showdown`
  } else if (room.finalStandings !== null) {
    message = 'Match over'
  } else {
    message = 'Waiting for the host to start'
  }
  return (
    <div className={`phase phase-${room.status.toLowerCase()}`}>
      <span role="status">{message}</span>
      <span className="phase-side">
        {room.deadlineEpochMs !== null && (
          <>
            {room.status === 'SHOWDOWN' && <span className="muted small">Next in</span>}
            {/* Keyed by deadline so each clock starts from a fresh reading. */}
            <Countdown key={room.deadlineEpochMs} state={state} />
          </>
        )}
      </span>
    </div>
  )
}

/** Ticks on its own so the rest of the room does not re-render four times a second. */
function Countdown({ state }: { state: RoomState }) {
  const now = useNow()
  const remaining = remainingMs(state, now)
  if (remaining === null) {
    return null
  }
  return (
    <span
      className={remaining <= URGENT_MS ? 'countdown is-urgent' : 'countdown'}
      role="timer"
      aria-label={`${Math.ceil(remaining / 1000)} seconds left`}
    >
      {formatCountdown(remaining)}
    </span>
  )
}

interface WaitingStageProps {
  room: RoomSnapshot
  /** The viewer's wallet balance. */
  myChips: number
  seated: boolean
  isHost: boolean
  busy: boolean
  onStart: () => void
}

/** Between matches, in the middle of the felt: the controls to start the next match. */
function WaitingStage({ room, myChips, seated, isHost, busy, onStart }: WaitingStageProps) {
  const enoughPlayers = room.players.length >= 2
  const playedBefore = room.finalStandings !== null
  const short = seated && !canAfford(myChips, room.buyIn)

  return (
    <div className="waiting">
      {short && (
        <p className="form-error stage-warning" role="alert">
          You have {formatChips(myChips)} chips, but this table's buy-in is{' '}
          {formatChips(room.buyIn)}. You need {formatChips(shortfall(myChips, room.buyIn))} more:
          claim your daily bonus in the <Link to="/wallet">wallet</Link>, or join a table with
          smaller blinds.
        </p>
      )}
      {isHost ? (
        <div className="waiting-actions">
          <button
            type="button"
            className="btn btn-primary btn-large"
            disabled={busy || !enoughPlayers || short}
            onClick={onStart}
          >
            {playedBefore ? 'Play again' : 'Start match'}
          </button>
          {!enoughPlayers && (
            <p className="muted small">
              You need at least two players. Share the invite link or add a bot to an empty seat.
            </p>
          )}
        </div>
      ) : (
        <p className="stage-note" role="status">
          {seated
            ? playedBefore
              ? 'Waiting for the host to start another match.'
              : 'Waiting for the host to start the match.'
            : 'This table is between matches.'}
        </p>
      )}
      {seated && !short && (
        <p className="muted small buy-in-note">
          Starting holds a buy-in of {formatChips(room.buyIn)} chips from each player as their
          stack. Whatever you have left comes back when the match ends.
        </p>
      )}
    </div>
  )
}
