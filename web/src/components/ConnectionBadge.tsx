import { useRealtime, type ConnectionStatus } from '../realtime/realtimeContext'

const LABELS: Record<ConnectionStatus, string> = {
  connecting: 'Connecting…',
  connected: 'Live',
  reconnecting: 'Reconnecting…',
}

/** Small indicator of the WebSocket's health. */
export function ConnectionBadge() {
  const { status } = useRealtime()
  return (
    <span className={`conn conn-${status}`} role="status" aria-label={`Connection: ${LABELS[status]}`}>
      <span className="conn-dot" aria-hidden="true" />
      {LABELS[status]}
    </span>
  )
}
