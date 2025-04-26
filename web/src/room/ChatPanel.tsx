import { useEffect, useRef, useState, type FormEvent } from 'react'
import { formatTime } from '../format'
import type { ChatMessage } from '../types'

const MAX_LENGTH = 200

interface ChatPanelProps {
  messages: ChatMessage[]
  myPlayerId: string | null
  /** Only seated, connected players can talk. */
  canSend: boolean
  onSend: (text: string) => boolean
}

export function ChatPanel({ messages, myPlayerId, canSend, onSend }: ChatPanelProps) {
  const [draft, setDraft] = useState('')
  const log = useRef<HTMLOListElement>(null)

  // Keep the newest message in view.
  useEffect(() => {
    const element = log.current
    if (element !== null) {
      element.scrollTop = element.scrollHeight
    }
  }, [messages.length])

  function submit(event: FormEvent) {
    event.preventDefault()
    const text = draft.trim()
    if (text.length > 0 && onSend(text)) {
      setDraft('')
    }
  }

  return (
    <section className="panel chat" aria-labelledby="chat-title">
      <h2 id="chat-title">Table chat</h2>
      <ol className="chat-log" ref={log} aria-live="polite" tabIndex={0} aria-label="Messages">
        {messages.length === 0 && <li className="muted small">No messages yet. Say hello.</li>}
        {messages.map((message, index) => (
          <li
            key={`${message.sentAt}-${message.playerId}-${index}`}
            className={message.playerId === myPlayerId ? 'chat-line is-me' : 'chat-line'}
          >
            <span className="chat-meta">
              <strong>{message.name}</strong>
              <time dateTime={message.sentAt}>{formatTime(message.sentAt)}</time>
            </span>
            <span className="chat-text">{message.text}</span>
          </li>
        ))}
      </ol>
      <form className="chat-form" onSubmit={submit}>
        <label className="visually-hidden" htmlFor="chat-input">
          Message
        </label>
        <input
          id="chat-input"
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
          maxLength={MAX_LENGTH}
          placeholder={canSend ? 'Message the table' : 'Take a seat to chat'}
          autoComplete="off"
          disabled={!canSend}
        />
        <button type="submit" className="btn" disabled={!canSend || draft.trim().length === 0}>
          Send
        </button>
      </form>
    </section>
  )
}
