import type { ReactNode } from 'react'
import { Link, NavLink } from 'react-router-dom'
import { useAuth, useSession } from '../auth/authContext'
import { formatChips } from '../format'
import { STAY_IN_LOBBY } from '../navigation'
import { ConnectionBadge } from './ConnectionBadge'
import { HowToPlay } from './HowToPlay'
import { SoundToggle } from '../sound/SoundToggle'

/** Page frame for signed-in screens: brand, navigation, connection state and account. */
export function Shell({ children }: { children: ReactNode }) {
  const { user } = useSession()
  const { signOut } = useAuth()

  return (
    <div className="shell">
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <header className="topbar">
        <Link to="/" state={STAY_IN_LOBBY} className="brand">
          <span aria-hidden="true">♠</span> Texas Hold&apos;em Arena
        </Link>
        <nav className="topnav" aria-label="Main">
          <NavLink to="/" end state={STAY_IN_LOBBY}>
            Lobby
          </NavLink>
          <NavLink to="/history">History</NavLink>
          <NavLink to="/wallet">Wallet</NavLink>
        </nav>
        <div className="topbar-account">
          <HowToPlay />
          <SoundToggle />
          <ConnectionBadge />
          <span className="user-chip">
            <strong>{user.username}</strong>
            <Link
              to="/wallet"
              className="chip-balance"
              aria-label={`${formatChips(user.chips)} chips. Open wallet`}
              title="Your chips"
            >
              <span className="chip-icon" aria-hidden="true" />
              {formatChips(user.chips)}
            </Link>
            <span className="rating" title="Your rating" aria-label={`Rating ${user.rating}`}>
              {user.rating}
            </span>
          </span>
          <button type="button" className="btn btn-quiet" onClick={signOut}>
            Sign out
          </button>
        </div>
      </header>
      <main id="main" className="page">
        {children}
      </main>
    </div>
  )
}
