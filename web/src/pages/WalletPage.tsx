import { Link } from 'react-router-dom'
import { useSession } from '../auth/authContext'
import { deltaTone, formatChips, formatDateTime, signedChips } from '../format'
import { transactionLabel } from '../game/stakes'
import { STAY_IN_LOBBY } from '../navigation'
import { DailyBonusButton } from '../wallet/DailyBonusButton'
import { useWallet } from '../wallet/useWallet'

/** The player's chip balance and the ledger behind it. */
export function WalletPage() {
  const { user } = useSession()
  const { wallet, claiming, claim } = useWallet()

  return (
    <section className="panel wallet" aria-labelledby="wallet-title">
      <div className="panel-head">
        <h1 id="wallet-title">Wallet</h1>
        <Link className="link" to="/" state={STAY_IN_LOBBY}>
          Back to lobby
        </Link>
      </div>

      <div className="wallet-summary">
        <p className="wallet-balance">
          <span className="muted small">Balance</span>
          <strong className="wallet-balance-amount">
            <span className="chip-icon" aria-hidden="true" />
            {formatChips(wallet?.balance ?? user.chips)}
          </strong>
          <span className="muted small">chips</span>
        </p>
        <DailyBonusButton wallet={wallet} claiming={claiming} onClaim={claim} />
      </div>
      <p className="muted small">
        A match holds its buy-in from the moment it starts and pays it back, with your winnings
        or less your losses, when it ends.
      </p>

      <h2 className="wallet-heading">Recent transactions</h2>
      {wallet === null ? (
        <p className="muted">Loading transactions…</p>
      ) : wallet.transactions.length === 0 ? (
        <p className="empty">No transactions yet.</p>
      ) : (
        <div className="table-scroll">
          <table className="results wallet-table">
            <thead>
              <tr>
                <th scope="col">When</th>
                <th scope="col">What</th>
                <th scope="col" className="num">
                  Change
                </th>
                <th scope="col" className="num">
                  Balance
                </th>
              </tr>
            </thead>
            <tbody>
              {wallet.transactions.map((transaction) => (
                <tr key={transaction.id}>
                  <td className="muted">{formatDateTime(transaction.createdAt)}</td>
                  <th scope="row">{transactionLabel(transaction)}</th>
                  <td className={`num ${deltaTone(transaction.amount)}`}>
                    {signedChips(transaction.amount)}
                  </td>
                  <td className="num">{formatChips(transaction.balanceAfter)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
