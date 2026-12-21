import { useState, type FormEvent } from 'react'
import { describeError } from '../api/client'
import { useAuth } from '../auth/authContext'

type Mode = 'signIn' | 'register'

const COPY: Record<Mode, { title: string; submit: string; switchPrompt: string; switchTo: string }> = {
  signIn: {
    title: 'Sign in',
    submit: 'Sign in',
    switchPrompt: 'New here?',
    switchTo: 'Create an account',
  },
  register: {
    title: 'Create your account',
    submit: 'Create account',
    switchPrompt: 'Already have an account?',
    switchTo: 'Sign in',
  },
}

export function AuthPage() {
  const { signIn, register } = useAuth()
  const [mode, setMode] = useState<Mode>('signIn')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const copy = COPY[mode]
  const registering = mode === 'register'

  function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    const request = registering ? register(username, password) : signIn(username, password)
    // On success this screen unmounts, so only the failure path touches state.
    request.catch((failure: unknown) => {
      setError(describeError(failure))
      setBusy(false)
    })
  }

  function switchMode() {
    setMode(registering ? 'signIn' : 'register')
    setError(null)
  }

  return (
    <main className="auth">
      <div className="auth-hero">
        <p className="auth-suits" aria-hidden="true">
          ♠ ♥ ♣ ♦
        </p>
        <h1>Texas Hold&apos;em Arena</h1>
        <p className="auth-tagline">
No-limit Texas Hold'em with friends or bots. Real-time tables, a chip wallet, ranked
          matches.
        </p>
      </div>
      <form className="panel auth-form" onSubmit={submit} aria-labelledby="auth-title">
        <h2 id="auth-title">{copy.title}</h2>
        <label className="field">
          <span>Username</span>
          <input
            name="username"
            value={username}
            onChange={(event) => setUsername(event.target.value)}
            autoComplete="username"
            autoCapitalize="none"
            spellCheck={false}
            required
            minLength={registering ? 3 : undefined}
            maxLength={registering ? 16 : 64}
            pattern={registering ? '[A-Za-z0-9_]{3,16}' : undefined}
            aria-describedby={registering ? 'username-hint' : undefined}
            autoFocus
          />
          {registering && (
            <small id="username-hint">3–16 letters, digits or underscores.</small>
          )}
        </label>
        <label className="field">
          <span>Password</span>
          <input
            name="password"
            type="password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            autoComplete={registering ? 'new-password' : 'current-password'}
            required
            minLength={registering ? 8 : undefined}
            maxLength={72}
            aria-describedby={registering ? 'password-hint' : undefined}
          />
          {registering && <small id="password-hint">At least 8 characters.</small>}
        </label>
        {error !== null && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
          {busy ? 'Please wait…' : copy.submit}
        </button>
        <p className="auth-switch">
          {copy.switchPrompt}{' '}
          <button type="button" className="link" onClick={switchMode}>
            {copy.switchTo}
          </button>
        </p>
      </form>
    </main>
  )
}
