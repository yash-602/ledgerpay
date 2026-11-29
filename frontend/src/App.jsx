import { useEffect, useState } from 'react'
import { api } from './api.js'
import { useSandbox } from './sandbox.js'
import Walkthrough from './pages/Walkthrough.jsx'
import Lab from './pages/Lab.jsx'

export const GITHUB_URL = 'https://github.com/yash-602/ledgerpay'

const TABS = [
  { id: 'walkthrough', label: 'How a payment works' },
  { id: 'lab', label: 'Failure lab' },
]

export default function App() {
  const [tab, setTab] = useState(() => (window.location.hash.slice(1) === 'lab' ? 'lab' : 'walkthrough'))
  const [ledger, setLedger] = useState(null)
  const sb = useSandbox()

  useEffect(() => {
    const onHash = () => setTab(window.location.hash.slice(1) === 'lab' ? 'lab' : 'walkthrough')
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  useEffect(() => {
    const load = () => api.get('/api/ledger/total').then(setLedger).catch(() => {})
    load()
    const id = setInterval(load, 10000)
    return () => clearInterval(id)
  }, [])

  const select = (id) => {
    window.location.hash = id
    setTab(id)
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <div className="logo">L</div>
          <div>
            <div className="brand-name">LedgerPay</div>
            <div className="brand-tag">What actually happens inside a payment system</div>
          </div>
        </div>
        <div className="topbar-right">
          {ledger && (
            <span className={`health ${ledger.balanced ? 'health-ok' : 'health-bad'}`}
                  title="Sum of every entry in the whole ledger. Double-entry bookkeeping means it is always exactly zero.">
              Σ all ledger entries = {ledger.total} {ledger.balanced ? '✓' : '✗'}
            </span>
          )}
          <a href="/swagger-ui.html" target="_blank" rel="noreferrer">API docs</a>
          <a href={GITHUB_URL} target="_blank" rel="noreferrer">Source code</a>
        </div>
      </header>

      <div className="intro">
        <p>
          LedgerPay is a payment backend built on a <strong>double-entry ledger</strong>, with row-level locking,
          idempotency keys, a payment state machine, signed webhooks, fraud rules and reconciliation. Everything below
          runs against the real server, and each request comes back with a <strong>trace</strong> of what the server did
          to process it.
        </p>
      </div>

      <nav className="tabs">
        {TABS.map((t) => (
          <button key={t.id} className={t.id === tab ? 'tab active' : 'tab'} onClick={() => select(t.id)}>{t.label}</button>
        ))}
      </nav>

      <main>
        {sb.error ? (
          <div className="notice notice-bad">
            Could not reach the server. If it was asleep it may need a minute to start; please refresh shortly.
          </div>
        ) : !sb.sandbox ? (
          <div className="notice notice-info">Setting up your private sandbox...</div>
        ) : tab === 'lab' ? (
          <Lab />
        ) : (
          <Walkthrough sb={sb} />
        )}
      </main>

      <footer className="footer">
        Java 17 · Spring Boot · PostgreSQL · React. Amounts are stored as integer paise; each visitor gets a private sandbox.
      </footer>
    </div>
  )
}
