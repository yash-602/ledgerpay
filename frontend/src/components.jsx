import { useCallback, useEffect, useRef, useState } from 'react'
import { formatMoney } from './money.js'

export function Card({ title, subtitle, actions, children }) {
  return (
    <section className="card">
      {(title || actions) && (
        <header className="card-header">
          <div>
            {title && <h2>{title}</h2>}
            {subtitle && <p className="muted">{subtitle}</p>}
          </div>
          {actions && <div className="card-actions">{actions}</div>}
        </header>
      )}
      {children}
    </section>
  )
}

const TONES = {
  CREATED: 'neutral', AUTHORIZED: 'info', CAPTURED: 'good', PARTIALLY_REFUNDED: 'warn', REFUNDED: 'warn',
  CANCELLED: 'neutral', FAILED: 'bad', PENDING: 'info', DELIVERED: 'good', APPROVE: 'good', REVIEW: 'warn',
  DECLINE: 'bad', PASSED: 'good', USER: 'neutral', SYSTEM: 'info', DEPOSIT: 'good', WITHDRAWAL: 'warn',
  TRANSFER: 'info', PAYMENT_AUTHORIZATION: 'info', PAYMENT_CAPTURE: 'good', PAYMENT_VOID: 'neutral',
  PAYMENT_REFUND: 'warn', ADJUSTMENT: 'neutral',
}

export function Badge({ value, tone }) {
  return <span className={`badge badge-${tone ?? TONES[value] ?? 'neutral'}`}>{String(value).replaceAll('_', ' ')}</span>
}

export function Amount({ value, currency, signed = false }) {
  const cls = signed ? (value < 0 ? 'amount debit' : 'amount credit') : 'amount'
  return <span className={cls}>{signed && value > 0 ? '+' : ''}{formatMoney(value, currency)}</span>
}

export function Stat({ label, value, hint, tone }) {
  return (
    <div className={`stat ${tone ? 'stat-' + tone : ''}`}>
      <div className="stat-label">{label}</div>
      <div className="stat-value">{value}</div>
      {hint && <div className="stat-hint">{hint}</div>}
    </div>
  )
}

export function Notice({ result }) {
  if (!result) return null
  if (result.error) {
    const risk = result.error.problem?.risk
    return (
      <div className="notice notice-bad">
        <strong>{result.error.problem?.title ?? 'Error'}:</strong> {result.error.message}
        {risk && <div className="notice-sub">Risk score {risk.score} ({risk.decision})</div>}
      </div>
    )
  }
  return <div className="notice notice-good">{result.message}</div>
}

/** Loads data on mount, optionally re-polls, and exposes reload(). */
export function useData(loader, { interval } = {}) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const loaderRef = useRef(loader)
  loaderRef.current = loader

  const reload = useCallback(async () => {
    try {
      setData(await loaderRef.current())
      setError(null)
    } catch (e) {
      setError(e)
    }
  }, [])

  useEffect(() => {
    reload()
    if (!interval) return undefined
    const id = setInterval(reload, interval)
    return () => clearInterval(id)
  }, [reload, interval])

  return { data, error, reload }
}

/** Wraps an async action with a busy flag and a success/error message. */
export function useAction() {
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState(null)

  const run = useCallback(async (fn, successMessage) => {
    setBusy(true)
    try {
      const value = await fn()
      setResult({ message: typeof successMessage === 'function' ? successMessage(value) : successMessage })
      return value
    } catch (e) {
      setResult({ error: e })
      return undefined
    } finally {
      setBusy(false)
    }
  }, [])

  return { busy, result, run, clear: () => setResult(null) }
}

export function AccountSelect({ accounts, value, onChange, filter = (a) => a.type === 'USER', placeholder = 'Select account' }) {
  return (
    <select value={value} onChange={(e) => onChange(e.target.value)}>
      <option value="">{placeholder}</option>
      {accounts.filter(filter).map((a) => (
        <option key={a.id} value={a.id}>
          {a.name} · {formatMoney(a.balance, a.currency)}
        </option>
      ))}
    </select>
  )
}

export function EntryList({ entries, accountsById, currency }) {
  return (
    <ul className="entries">
      {entries.map((e) => (
        <li key={e.id}>
          <span>{accountsById[e.accountId]?.name ?? e.accountId.slice(0, 8)}</span>
          <Amount value={e.amount} currency={currency} signed />
        </li>
      ))}
    </ul>
  )
}
