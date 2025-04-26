import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { ApiError, api, setAuthToken, setUnauthorizedHandler } from '../api/client'
import type { AuthResponse, UserProfile } from '../types'
import { AuthContext, type AuthApi, type AuthState } from './authContext'

const TOKEN_KEY = 'cardarena.token'
const USER_KEY = 'cardarena.user'

function readStoredUser(): UserProfile | null {
  try {
    const raw = localStorage.getItem(USER_KEY)
    if (raw === null) {
      return null
    }
    // A profile saved by an older version of the app has no chip balance yet.
    return { chips: 0, ...(JSON.parse(raw) as Partial<UserProfile>) } as UserProfile
  } catch {
    return null
  }
}

function persist(token: string, user: UserProfile): void {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

function clearStored(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>(() =>
    localStorage.getItem(TOKEN_KEY) === null ? { status: 'signedOut' } : { status: 'loading' },
  )

  const signOut = useCallback(() => {
    clearStored()
    setAuthToken(null)
    setState({ status: 'signedOut' })
  }, [])

  // Any request that comes back 401 means the stored token is no longer accepted.
  useEffect(() => {
    setUnauthorizedHandler(signOut)
    return () => setUnauthorizedHandler(null)
  }, [signOut])

  // Restore a saved session, checking with the server that the token still works.
  useEffect(() => {
    const token = localStorage.getItem(TOKEN_KEY)
    if (token === null) {
      return
    }
    let cancelled = false
    setAuthToken(token)
    api
      .me()
      .then((user) => {
        if (!cancelled) {
          persist(token, user)
          setState({ status: 'signedIn', token, user })
        }
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return
        }
        const cached = readStoredUser()
        if (error instanceof ApiError && error.status !== 401 && cached !== null) {
          // The server is unreachable, not rejecting us: keep the session and let the
          // app's reconnect logic take over.
          setState({ status: 'signedIn', token, user: cached })
        } else {
          signOut()
        }
      })
    return () => {
      cancelled = true
    }
  }, [signOut])

  const accept = useCallback((response: AuthResponse) => {
    persist(response.token, response.user)
    setAuthToken(response.token)
    setState({ status: 'signedIn', token: response.token, user: response.user })
  }, [])

  const signIn = useCallback(
    async (username: string, password: string) => accept(await api.login(username, password)),
    [accept],
  )

  const register = useCallback(
    async (username: string, password: string) => accept(await api.register(username, password)),
    [accept],
  )

  const refreshProfile = useCallback(async () => {
    const user = await api.me()
    setState((current) => {
      if (current.status !== 'signedIn') {
        return current
      }
      persist(current.token, user)
      return { ...current, user }
    })
  }, [])

  const setChips = useCallback((balance: number) => {
    setState((current) => {
      if (current.status !== 'signedIn' || current.user.chips === balance) {
        return current
      }
      const user = { ...current.user, chips: balance }
      persist(current.token, user)
      return { ...current, user }
    })
  }, [])

  const value = useMemo<AuthApi>(
    () => ({ state, signIn, register, signOut, refreshProfile, setChips }),
    [state, signIn, register, signOut, refreshProfile, setChips],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
