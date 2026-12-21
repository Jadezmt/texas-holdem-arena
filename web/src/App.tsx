import { Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth/authContext'
import { Shell } from './components/Shell'
import { AuthPage } from './pages/AuthPage'
import { HistoryPage } from './pages/HistoryPage'
import { LobbyPage } from './pages/LobbyPage'
import { RoomPage } from './pages/RoomPage'
import { WalletPage } from './pages/WalletPage'
import { RealtimeProvider } from './realtime/RealtimeProvider'
import { WalletSync } from './wallet/WalletSync'

export default function App() {
  const { state } = useAuth()

  if (state.status === 'loading') {
    return (
      <div className="splash" role="status">
        Loading Texas Hold'em Arena…
      </div>
    )
  }
  if (state.status === 'signedOut') {
    return <AuthPage />
  }
  return (
    // Keyed by token so a different account always gets a fresh socket.
    <RealtimeProvider key={state.token} token={state.token}>
      <WalletSync />
      <Shell>
        <Routes>
          <Route path="/" element={<LobbyPage />} />
          <Route path="/rooms/:code" element={<RoomPage />} />
          <Route path="/history" element={<HistoryPage />} />
          <Route path="/wallet" element={<WalletPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </Shell>
    </RealtimeProvider>
  )
}
