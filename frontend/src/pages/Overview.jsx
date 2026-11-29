import { api } from '../api.js'
import { Amount, Badge, Card, EntryList, Stat, useData } from '../components.jsx'
import { formatMoney, formatTime } from '../money.js'

export default function Overview({ accountsById }) {
  const summary = useData(() => api.get('/api/dashboard'), { interval: 5000 })
  const recent = useData(() => api.get('/api/ledger/transactions?limit=12'), { interval: 5000 })
  const s = summary.data

  return (
    <>
      <Card>
        <div className="hero">
          <h1>Every rupee is accounted for twice.</h1>
          <p>
            Each money movement is stored as debit and credit entries that sum to exactly zero. Balances are derived
            from those entries, accounts are locked while they change, retries are idempotent, and a reconciliation job
            proves the books still balance. Try a transfer or a payment and watch the ledger below.
          </p>
        </div>
      </Card>

      {s && (
        <div className="stats">
          <Stat label="Ledger total" value={s.ledgerTotal} tone={s.ledgerBalanced ? 'good' : 'bad'}
                hint={s.ledgerBalanced ? 'Balanced: must always be 0' : 'Out of balance'} />
          <Stat label="Customer funds held" value={formatMoney(s.customerFundsHeld, s.currency)}
                hint="Deposits minus withdrawals" />
          <Stat label="Authorized, not captured" value={formatMoney(s.paymentHolds, s.currency)} hint="PAYMENT_HOLDS" />
          <Stat label="Fees earned" value={formatMoney(s.feesEarned, s.currency)} hint="2% per captured payment" />
          <Stat label="Accounts" value={s.userAccounts} hint={`${s.transactions} journal transactions`} />
          <Stat label="Risk decisions" value={`${s.fraudDeclines} declined`} hint={`${s.fraudReviews} flagged for review`} />
        </div>
      )}

      {s && (
        <div className="grid-2">
          <Card title="Payments by status">
            <div className="chips">
              {Object.entries(s.paymentsByStatus).map(([status, count]) => (
                <span key={status} className="chip"><Badge value={status} /> {count}</span>
              ))}
            </div>
          </Card>
          <Card title="Webhook deliveries">
            <div className="chips">
              {Object.entries(s.webhookDeliveries).map(([status, count]) => (
                <span key={status} className="chip"><Badge value={status} /> {count}</span>
              ))}
            </div>
            <p className="muted small">
              Last reconciliation:{' '}
              {s.lastReconciliation
                ? <><Badge value={s.lastReconciliation.status} /> {s.lastReconciliation.summary} ({formatTime(s.lastReconciliation.at)})</>
                : 'not run yet'}
            </p>
          </Card>
        </div>
      )}

      <Card title="Latest journal transactions" subtitle="Each row is one business event; its entries always sum to zero.">
        <table>
          <thead>
            <tr><th>Type</th><th>Description</th><th>Entries</th><th className="right">Amount</th><th>Time</th></tr>
          </thead>
          <tbody>
            {(recent.data ?? []).map((t) => {
              const currency = accountsById[t.entries[0]?.accountId]?.currency ?? 'INR'
              return (
                <tr key={t.id}>
                  <td><Badge value={t.type} /></td>
                  <td>{t.description}</td>
                  <td><EntryList entries={t.entries} accountsById={accountsById} currency={currency} /></td>
                  <td className="right"><Amount value={t.amount} currency={currency} /></td>
                  <td className="nowrap muted">{formatTime(t.createdAt)}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </Card>
    </>
  )
}
