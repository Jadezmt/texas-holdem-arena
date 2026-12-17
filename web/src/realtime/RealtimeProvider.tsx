import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { api } from '../api/client'
import { useToasts } from '../components/toastContext'
import type { ErrorMessage } from '../types'
import {
  RealtimeContext,
  useSubscription,
  type ConnectionStatus,
  type RealtimeApi,
} from './realtimeContext'

const HEARTBEAT_MS = 10_000
const RECONNECT_DELAY_MS = 2_000

interface Registration {
  destination: string
  deliver: (message: IMessage) => void
  /** The live broker subscription, or null while the socket is down. */
  active: StompSubscription | null
}

/** Same host that served the page; Vite (dev) or nginx (prod) forwards /ws to the server. */
function brokerUrl(): string {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${scheme}://${window.location.host}/ws`
}

/**
 * Owns the app's single STOMP connection. Components declare what they want to hear with
 * {@link useSubscription}; this provider keeps those subscriptions alive across reconnects.
 */
export function RealtimeProvider({ token, children }: { token: string; children: ReactNode }) {
  const clientRef = useRef<Client | null>(null)
  const registrations = useRef(new Map<number, Registration>())
  const nextId = useRef(1)
  const [status, setStatus] = useState<ConnectionStatus>('connecting')
  const [epoch, setEpoch] = useState(0)

  useEffect(() => {
    const client = new Client({
      brokerURL: brokerUrl(),
      connectHeaders: { Authorization: `Bearer ${token}` },
      heartbeatIncoming: HEARTBEAT_MS,
      heartbeatOutgoing: HEARTBEAT_MS,
      reconnectDelay: RECONNECT_DELAY_MS,
    })
    const known = registrations.current

    client.onConnect = () => {
      for (const registration of known.values()) {
        registration.active = client.subscribe(registration.destination, registration.deliver)
      }
      setStatus('connected')
      setEpoch((current) => current + 1)
    }
    client.onWebSocketClose = () => {
      for (const registration of known.values()) {
        registration.active = null
      }
      setStatus('reconnecting')
    }
    client.onStompError = () => {
      // The broker refuses the session when the token is no longer valid. Asking the API
      // settles it: a 401 there signs the user out through the shared handler.
      api.me().catch(() => undefined)
    }

    clientRef.current = client
    client.activate()
    return () => {
      clientRef.current = null
      for (const registration of known.values()) {
        registration.active = null
      }
      void client.deactivate()
    }
  }, [token])

  const subscribe = useCallback(
    <T,>(destination: string, onMessage: (body: T) => void): (() => void) => {
      const id = nextId.current++
      const registration: Registration = {
        destination,
        deliver: (message) => onMessage(JSON.parse(message.body) as T),
        active: null,
      }
      registrations.current.set(id, registration)
      const client = clientRef.current
      if (client?.connected) {
        registration.active = client.subscribe(destination, registration.deliver)
      }
      return () => {
        registrations.current.delete(id)
        if (registration.active !== null && clientRef.current?.connected) {
          registration.active.unsubscribe()
        }
        registration.active = null
      }
    },
    [],
  )

  const publish = useCallback((destination: string, body: unknown): boolean => {
    const client = clientRef.current
    if (!client?.connected) {
      return false
    }
    client.publish({
      destination,
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body),
    })
    return true
  }, [])

  const value = useMemo<RealtimeApi>(
    () => ({ status, epoch, subscribe, publish }),
    [status, epoch, subscribe, publish],
  )

  return (
    <RealtimeContext.Provider value={value}>
      <ServerErrors />
      {children}
    </RealtimeContext.Provider>
  )
}

/** Commands sent over the socket have no response; rejections come back on this queue. */
function ServerErrors() {
  const { notify } = useToasts()
  useSubscription<ErrorMessage>('/user/queue/errors', (error) => notify(error.message, 'error'))
  return null
}
