import { createContext, useContext } from 'react'
import type { UserProfile } from '../types'

export type AuthState =
  | { status: 'loading' }
  | { status: 'signedOut' }
  | { status: 'signedIn'; token: string; user: UserProfile }

export interface AuthApi {
  state: AuthState
  signIn: (username: string, password: string) => Promise<void>
  register: (username: string, password: string) => Promise<void>
  signOut: () => void
  /** Re-reads the profile, e.g. after a match changed the player's rating. */
  refreshProfile: () => Promise<void>
  /** Records a wallet balance the server just reported, without a round trip. */
  setChips: (balance: number) => void
}

export const AuthContext = createContext<AuthApi | null>(null)

export function useAuth(): AuthApi {
  const context = useContext(AuthContext)
  if (context === null) {
    throw new Error('useAuth must be used inside <AuthProvider>')
  }
  return context
}

/** The signed-in session. Only call from components rendered behind the sign-in gate. */
export function useSession(): { token: string; user: UserProfile } {
  const { state } = useAuth()
  if (state.status !== 'signedIn') {
    throw new Error('useSession requires a signed-in user')
  }
  return state
}
