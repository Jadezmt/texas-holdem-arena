import { useState, type CSSProperties, type ReactNode } from 'react'
import { CardBack, CardFace } from '../components/CardFace'
import { formatChips } from '../format'
import { actionLabel, actionTone, streetLabel } from '../game/betting'
import { cardId, includesCard } from '../game/cards'
import { describeHand, handRankLabel } from '../game/hands'
import { wasUncontested } from '../game/pots'
import { rotateToViewer, seatPositions, type SeatPosition } from '../game/seats'
import { useNow } from '../hooks'
import { remainingMs, type RoomState } from '../state/roomState'
import type { Card, HandEntry, HandView, PlayerView, RoomSnapshot } from '../types'

const BOARD_SIZE = 5
const URGENT_MS = 5000

interface PokerTableProps {
  state: RoomState
  room: RoomSnapshot
  /** The viewer's own hole cards for the hand on screen, if they hold any. */
  hand: HandView | null
  myPlayerId: string | null
  /** Whether the viewer may manage bots right now (host, between matches). */
  canManage: boolean
  busy: boolean
  onAddBot: () => void
  onRemoveBot: (playerId: string) => void
  /** Shown in the middle of the felt between matches instead of the board. */
  children?: ReactNode
}

function positionStyle(position: SeatPosition): CSSProperties {
  return { '--sx': position.x, '--sy': position.y } as CSSProperties
}

/**
 * The table as players see it: an oval of felt with the seats around it, the viewer at the
 * bottom, and the community cards and pot in the middle.
 */
export function PokerTable({
  state,
  room,
  hand,
  myPlayerId,
  canManage,
  busy,
  onAddBot,
  onRemoveBot,
  children,
}: PokerTableProps) {
  const waiting = room.status === 'WAITING'
  const showdown = room.status === 'SHOWDOWN' ? room.showdown : null
  const seated = rotateToViewer(room.players, myPlayerId)
  // Between matches every chair is drawn so the host can fill the empty ones; during a
  // match nobody can join, so only the players are placed and they spread out evenly.
  const slots = waiting ? Math.max(room.maxPlayers, seated.length) : seated.length
  const positions = seatPositions(slots)
  const entries = new Map(showdown?.entries.map((entry) => [entry.playerId, entry]) ?? [])

  // The hand pointed out on the board: the winner's at showdown, otherwise the viewer's own.
  const winningHand = showdown?.entries.find((entry) => entry.winner && entry.bestCards !== null)
  const marked = winningHand?.bestCards ?? (showdown === null ? (hand?.bestCards ?? null) : null)
  const mark = winningHand === undefined ? 'made' : 'win'
  const board = showdown?.board ?? room.board

  return (
    <div className={`felt-wrap felt-${room.status.toLowerCase()} seats-${slots}`}>
      <div className="felt" aria-hidden="true" />

      <div className="felt-centre">
        {waiting ? (
          children
        ) : (
          <>
            <p className="street" role="status">
              {showdown !== null
                ? wasUncontested(showdown)
                  ? 'Hand over'
                  : 'Showdown'
                : room.turn === null && room.street !== null
                  ? `${streetLabel(room.street)} · all-in`
                  : room.street !== null
                    ? streetLabel(room.street)
                    : ''}
            </p>
            <ol className="board" aria-label="Community cards">
              {Array.from({ length: BOARD_SIZE }, (_, index) => {
                const card: Card | undefined = board[index]
                if (card === undefined) {
                  return <li key={`slot-${index}`} className="board-slot" aria-hidden="true" />
                }
                const inMarked = includesCard(marked, card)
                return (
                  // Keyed by hand and card, so a newly dealt card mounts and animates in.
                  <li
                    key={`${room.handNumber}-${cardId(card)}`}
                    className="board-card"
                    style={{ '--i': index < 3 ? index : 0 } as CSSProperties}
                  >
                    <CardFace
                      card={card}
                      size="md"
                      mark={inMarked ? mark : undefined}
                      dim={mark === 'win' && !inMarked}
                    />
                  </li>
                )
              })}
            </ol>
            <p className="pot" aria-label={`Pot: ${formatChips(room.pot)} chips`}>
              <span className="chip-icon" aria-hidden="true" />
              Pot{' '}
              {/* Keyed by amount so the number bumps whenever chips arrive. */}
              <strong key={room.pot} className="pot-amount">
                {formatChips(showdown?.pot ?? room.pot)}
              </strong>
            </p>
          </>
        )}
      </div>

      <ul className="table-seats" aria-label="Players">
        {seated.map((player, index) => (
          <TableSeat
            key={player.playerId}
            state={state}
            room={room}
            player={player}
            position={positions[index]}
            isMe={player.playerId === myPlayerId}
            hand={player.playerId === myPlayerId ? hand : null}
            entry={entries.get(player.playerId) ?? null}
            canRemove={canManage && player.bot}
            busy={busy}
            onRemove={() => onRemoveBot(player.playerId)}
          />
        ))}
        {waiting &&
          positions.slice(seated.length).map((position, index) => (
            <li
              key={`empty-${index}`}
              className={`seat-slot side-${position.side}`}
              style={positionStyle(position)}
            >
              <div className="seat-pod seat-empty">
                <div className="seat-plate">
                  <span className="seat-avatar" aria-hidden="true">
                    +
                  </span>
                  <span className="seat-id">
                    <span className="muted">Empty seat</span>
                    {canManage && index === 0 && (
                      <button
                        type="button"
                        className="btn btn-small"
                        disabled={busy}
                        onClick={onAddBot}
                      >
                        Add bot
                      </button>
                    )}
                  </span>
                </div>
              </div>
            </li>
          ))}
      </ul>

    </div>
  )
}

interface TableSeatProps {
  state: RoomState
  room: RoomSnapshot
  player: PlayerView
  position: SeatPosition
  isMe: boolean
  hand: HandView | null
  /** This seat's line of the finished hand, during the showdown. */
  entry: HandEntry | null
  canRemove: boolean
  busy: boolean
  onRemove: () => void
}

function TableSeat({
  state,
  room,
  player,
  position,
  isMe,
  hand,
  entry,
  canRemove,
  busy,
  onRemove,
}: TableSeatProps) {
  const waiting = room.status === 'WAITING'
  const turn = room.turn
  const acting = turn !== null && turn.playerId === player.playerId
  const out = !waiting && !player.inHand
  const winner = entry?.winner === true
  const offline = !player.connected || player.sittingOut

  const classes = ['seat-pod']
  if (isMe) {
    classes.push('is-me')
  }
  if (acting) {
    classes.push('is-turn')
  }
  if (player.folded) {
    classes.push('is-folded')
  }
  if (out) {
    classes.push('is-out')
  }
  if (winner) {
    classes.push('is-winner')
  }
  if (offline) {
    classes.push('is-offline')
  }

  return (
    <li
      className={`seat-slot side-${position.side} ${position.y < 0 ? 'is-upper' : 'is-lower'}${isMe ? ' slot-me' : ''}`}
      style={positionStyle(position)}
    >
      <div className={classes.join(' ')}>
        <SeatCards room={room} player={player} isMe={isMe} hand={hand} entry={entry} />
        {isMe && <MadeHand room={room} player={player} hand={hand} />}
        <div className="seat-plate">
          <span className="seat-avatar" aria-hidden="true">
            {player.bot ? '🤖' : player.name.charAt(0).toUpperCase()}
          </span>
          <span className="seat-id">
            <span className="seat-name">
              {player.name}
              {isMe && <span className="visually-hidden"> (you)</span>}
            </span>
            <SeatStack room={room} player={player} out={out} />
          </span>
          <SeatMarkers room={room} player={player} />
          {acting && room.deadlineEpochMs !== null && (
            // Keyed by decision so the bar starts full for every new turn.
            <TurnClock key={turn.actionId} state={state} />
          )}
        </div>
        <SeatLabel room={room} player={player} entry={entry} acting={acting} offline={offline} />
        {winner && entry !== null && entry.won > 0 && (
          <span className="seat-won" aria-hidden="true">
            +{formatChips(entry.won)}
          </span>
        )}
        {/* Chips put in on this street, lying between the seat and the pot. */}
        {room.status === 'PLAYING' && player.bet > 0 && (
          <span
            key={`${room.handNumber}-${room.street}`}
            className="bet-spot"
            aria-label={`${formatChips(player.bet)} chips bet`}
          >
            <span className="chip-icon" aria-hidden="true" />
            {formatChips(player.bet)}
          </span>
        )}
        {canRemove && (
          <button
            type="button"
            className="btn seat-remove"
            disabled={busy}
            onClick={onRemove}
            aria-label={`Remove ${player.name}`}
            title={`Remove ${player.name}`}
          >
            <span aria-hidden="true">×</span>
          </button>
        )}
      </div>
    </li>
  )
}

/** Two hole cards: face up when they are the viewer's or public, otherwise backs. */
function SeatCards({
  room,
  player,
  isMe,
  hand,
  entry,
}: Pick<TableSeatProps, 'room' | 'player' | 'isMe' | 'hand' | 'entry'>) {
  if (room.status === 'WAITING' || !player.inHand) {
    return null
  }
  const size = isMe ? 'md' : 'sm'
  const faces = player.holeCards ?? entry?.cards ?? hand?.cards ?? null
  if (faces === null) {
    if (player.folded) {
      return null
    }
    return (
      <span key={room.handNumber} className="seat-cards" aria-label={`${player.name} holds two cards`}>
        <CardBack size={size} />
        <CardBack size={size} />
      </span>
    )
  }
  // Point out the cards that count: the winner's at showdown, the viewer's own while playing.
  const marked = entry !== null ? (entry.winner ? entry.bestCards : null) : (hand?.bestCards ?? null)
  const mark = entry !== null ? 'win' : 'made'
  return (
    <ul
      key={room.handNumber}
      className="seat-cards"
      aria-label={isMe ? 'Your hole cards' : `${player.name}'s hole cards`}
    >
      {faces.map((card) => (
        <li key={cardId(card)}>
          <CardFace card={card} size={size} mark={includesCard(marked, card) ? mark : undefined} />
        </li>
      ))}
    </ul>
  )
}

/**
 * What the viewer's own cards make right now - "Ace high" from the deal, then whatever the
 * board adds - so they never have to work it out or wait for the showdown to be told.
 */
function MadeHand({
  room,
  player,
  hand,
}: Pick<TableSeatProps, 'room' | 'player' | 'hand'>) {
  if (room.status !== 'PLAYING' || !player.inHand || player.folded || hand === null || hand.handRank === null) {
    return null
  }
  const text = describeHand(hand.handRank, hand.bestCards)
  return (
    <span className="made-hand" role="status" aria-label={`Your hand: ${text}`}>
      {text}
    </span>
  )
}

function SeatStack({ room, player, out }: { room: RoomSnapshot; player: PlayerView; out: boolean }) {
  if (room.status === 'WAITING') {
    return <span className="seat-stack muted">Rating {player.rating}</span>
  }
  if (out && player.stack === 0) {
    return <span className="seat-stack seat-out">Out</span>
  }
  return (
    <span className="seat-stack" aria-label={`${formatChips(player.stack)} chips`}>
      <span className="chip-icon" aria-hidden="true" />
      {formatChips(player.stack)}
    </span>
  )
}

/** Dealer button and blinds while a hand is on; who is who between matches. */
function SeatMarkers({ room, player }: { room: RoomSnapshot; player: PlayerView }) {
  if (room.status === 'WAITING') {
    return player.playerId === room.hostPlayerId ? (
      <span className="seat-markers is-waiting">
        <span className="tag tag-host">Host</span>
      </span>
    ) : null
  }
  return (
    <span className="seat-markers">
      {player.playerId === room.dealerId && (
        <span className="marker marker-dealer" title="Dealer button">
          D<span className="visually-hidden">ealer</span>
        </span>
      )}
      {player.playerId === room.smallBlindId && (
        <span className="marker marker-blind" title="Small blind">
          SB
        </span>
      )}
      {player.playerId === room.bigBlindId && (
        <span className="marker marker-blind" title="Big blind">
          BB
        </span>
      )}
    </span>
  )
}

/** One line under the seat: what the hand was, what they just did, or why they are idle. */
function SeatLabel({
  room,
  player,
  entry,
  acting,
  offline,
}: {
  room: RoomSnapshot
  player: PlayerView
  entry: HandEntry | null
  acting: boolean
  offline: boolean
}) {
  let text: string | null = null
  let tone = 'idle'
  if (room.status === 'WAITING') {
    text = player.connected ? null : 'Offline'
    tone = 'fold'
  } else if (entry !== null) {
    if (entry.folded) {
      text = 'Folded'
      tone = 'fold'
    } else if (entry.handRank !== null) {
      text = handRankLabel(entry.handRank)
      tone = entry.winner ? 'win' : 'idle'
    } else if (entry.winner) {
      text = 'Wins'
      tone = 'win'
    }
  } else if (player.folded) {
    text = 'Fold'
    tone = 'fold'
  } else if (acting) {
    text = offline ? 'Away' : 'To act'
    tone = 'turn'
  } else if (player.lastAction !== null) {
    text = actionLabel(player.lastAction)
    tone = actionTone(player.lastAction)
  } else if (player.allIn) {
    text = 'All-in'
    tone = 'raise'
  } else if (player.inHand && offline) {
    text = player.sittingOut ? 'Sitting out' : 'Offline'
    tone = 'fold'
  }
  // The row is always rendered so seats do not change height as labels come and go.
  return (
    <span className={`seat-label tone-${tone}`}>
      {text}
      {player.allIn && entry === null && text !== null && !text.startsWith('All-in') && (
        <span className="tag tag-allin">All-in</span>
      )}
    </span>
  )
}

/** How much of the acting seat's time is left, as a draining bar. */
function TurnClock({ state }: { state: RoomState }) {
  const now = useNow(200)
  const remaining = remainingMs(state, now) ?? 0
  // The server does not say how long a turn is, so the time left when this turn first
  // appeared stands in for the whole.
  const [total] = useState(() => Math.max(1, remainingMs(state, Date.now()) ?? 1))
  const fraction = Math.min(1, remaining / total)
  return (
    <span
      className={remaining <= URGENT_MS ? 'turn-clock is-urgent' : 'turn-clock'}
      role="timer"
      aria-label={`${Math.ceil(remaining / 1000)} seconds left`}
    >
      <span className="turn-clock-fill" style={{ transform: `scaleX(${fraction})` }} />
    </span>
  )
}
