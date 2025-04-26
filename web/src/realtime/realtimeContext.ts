import { createContext, useContext, useEffect, useRef } from 'react'

export type ConnectionStatus = 'connecting' | 'connected' | 'reconnecting'

export interface RealtimeApi {
  status: ConnectionStatus
  /**
   * Counts successful connections. It changes on every reconnect, which is the cue for
   * screens to re-read their state over REST and so recover anything missed while offline.
   */
  epoch: number
  /**
   * Registers interest in a destination and returns a function that cancels it. The
   * subscription outlives disconnects: it is re-established on every reconnect.
   */
  subscribe: <T>(destination: string, onMessage: (body: T) => void) => () => void
  /** Sends a JSON command. Returns false if the socket is down and nothing was sent. */
  publish: (destination: string, body: unknown) => boolean
}

export const RealtimeContext = createContext<RealtimeApi | null>(null)

export function useRealtime(): RealtimeApi {
  const context = useContext(RealtimeContext)
  if (context === null) {
    throw new Error('useRealtime must be used inside <RealtimeProvider>')
  }
  return context
}

/** Subscribes for the lifetime of the component; pass null to stay unsubscribed. */
export function useSubscription<T>(destination: string | null, onMessage: (body: T) => void): void {
  const { subscribe } = useRealtime()
  const handler = useRef(onMessage)
  useEffect(() => {
    handler.current = onMessage
  })
  useEffect(() => {
    if (destination === null) {
      return
    }
    return subscribe<T>(destination, (body) => handler.current(body))
  }, [destination, subscribe])
}
