import { api } from '../api.js'
import { Amount, Badge, Card, useData } from '../components.jsx'
import { formatTime } from '../money.js'

const RULES = [
  ['AMOUNT_LIMIT', 'DECLINE', 'A single transfer, withdrawal or payment above ₹50,000.'],
  ['VELOCITY', 'DECLINE', 'More than 5 attempts from one account within 60 seconds (card-testing and account-takeover pattern).'],
  ['ANOMALY', 'REVIEW', 'At least ₹5,000 and more than 5x the account’s average recent debit. Allowed, but flagged for a human.'],
]

export default function Risk({ accountsById }) {
  const checks = useData(() => api.get('/api/fraud/checks?limit=60'), { interval: 5000 })

  return (
    <>
      <Card title="Risk rules" subtitle="Evaluated before any money leaves a customer account. Every decision is stored for audit.">
        <table>
          <thead><tr><th>Rule</th><th>Outcome</th><th>Fires when</th></tr></thead>
          <tbody>
            {RULES.map(([rule, outcome, text]) => (
              <tr key={rule}><td><code>{rule}</code></td><td><Badge value={outcome} /></td><td>{text}</td></tr>
            ))}
          </tbody>
        </table>
      </Card>
      <Card title="Recent decisions">
        <table>
          <thead><tr><th>Account</th><th>Operation</th><th className="right">Amount</th><th>Decision</th><th>Score</th><th>Reasons</th><th>Time</th></tr></thead>
          <tbody>
            {(checks.data ?? []).map((c) => (
              <tr key={c.id}>
                <td>{accountsById[c.accountId]?.name ?? c.accountId.slice(0, 8)}</td>
                <td>{c.operation}</td>
                <td className="right"><Amount value={c.amount} currency={accountsById[c.accountId]?.currency} /></td>
                <td><Badge value={c.decision} /></td>
                <td>{c.score}</td>
                <td className="small">{c.reasons || <span className="muted">none</span>}</td>
                <td className="muted nowrap">{formatTime(c.createdAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  )
}
