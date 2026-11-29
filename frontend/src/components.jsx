import { formatMoney } from './money.js'

const STAGE_LABELS = {
  REQUEST: 'Request',
  IDEMPOTENCY: 'Idempotency',
  VALIDATION: 'Rules',
  FRAUD: 'Risk',
  LOCK: 'Lock',
  FUNDS: 'Funds',
  LEDGER: 'Ledger',
  STATE: 'State',
  OUTBOX: 'Outbox',
  COMMIT: 'Commit',
  ROLLBACK: 'Rollback',
}

export function Badge({ children, tone = 'neutral' }) {
  return <span className={`badge badge-${tone}`}>{children}</span>
}

export function Amount({ value, currency = 'INR', signed = false }) {
  const cls = signed ? (value < 0 ? 'amount debit' : value > 0 ? 'amount credit' : 'amount') : 'amount'
  return <span className={cls}>{signed && value > 0 ? '+' : ''}{formatMoney(value, currency)}</span>
}

/** HTTP status, replay flag and round-trip time for one request. */
export function ResponseLine({ res, label }) {
  if (!res) return null
  const tone = res.ok ? 'good' : res.status === 409 ? 'warn' : 'bad'
  return (
    <div className="response-line">
      {label && <strong>{label}</strong>}
      <Badge tone={tone}>HTTP {res.status}</Badge>
      {res.replayed && <Badge tone="warn">Idempotent-Replayed: true</Badge>}
      <span className="muted small">{res.elapsedMs} ms round trip</span>
    </div>
  )
}

/** The backend's own account of what it did, step by step. */
export function TraceTimeline({ trace }) {
  if (!trace?.length) return null
  return (
    <ol className="trace">
      {trace.map((step, i) => (
        <li key={i} className={`trace-step stage-${step.stage}`}>
          <div className="trace-head">
            <span className="stage-tag">{STAGE_LABELS[step.stage] ?? step.stage}</span>
            <span className="trace-title">{step.title}</span>
            <span className="trace-time">{step.atMs.toFixed(1)} ms</span>
          </div>
          {step.detail && step.stage !== 'REQUEST' && <div className="trace-detail">{step.detail}</div>}
          {step.stage === 'LEDGER' && step.data?.entries && (
            <EntriesTable entries={step.data.entries} currency={step.data.currency} />
          )}
        </li>
      ))}
    </ol>
  )
}

/** A journal transaction as debits and credits, with each balance before and after. */
export function EntriesTable({ entries, currency }) {
  const sum = entries.reduce((s, e) => s + e.amount, 0)
  return (
    <table className="entries">
      <thead>
        <tr><th>Account</th><th className="right">Debit</th><th className="right">Credit</th><th className="right">Balance before → after</th></tr>
      </thead>
      <tbody>
        {entries.map((e, i) => (
          <tr key={i}>
            <td>{e.account}</td>
            <td className="right">{e.amount < 0 ? <Amount value={e.amount} currency={currency} signed /> : ''}</td>
            <td className="right">{e.amount > 0 ? <Amount value={e.amount} currency={currency} signed /> : ''}</td>
            <td className="right nowrap muted">
              {formatMoney(e.balanceBefore, currency)} → <strong>{formatMoney(e.balanceAfter, currency)}</strong>
            </td>
          </tr>
        ))}
      </tbody>
      <tfoot>
        <tr><td colSpan="4" className={sum === 0 ? 'sum-ok' : 'sum-bad'}>Sum of entries: {sum} {sum === 0 ? '✓ balanced' : '✗'}</td></tr>
      </tfoot>
    </table>
  )
}

export function Notice({ tone = 'info', children }) {
  return <div className={`notice notice-${tone}`}>{children}</div>
}

/** "What to notice" bullets under a step. */
export function Takeaways({ items }) {
  return (
    <ul className="takeaways">
      {items.map((t, i) => <li key={i}>{t}</li>)}
    </ul>
  )
}
