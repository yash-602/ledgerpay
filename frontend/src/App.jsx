import { useEffect, useMemo, useState } from 'react'
import { api } from './api.js'
import { useData } from './components.jsx'
import Overview from './pages/Overview.jsx'
import Accounts from './pages/Accounts.jsx'
import Transfers from './pages/Transfers.jsx'
import Payments from './pages/Payments.jsx'
import Webhooks from './pages/Webhooks.jsx'
import Risk from './pages/Risk.jsx'
import Reconciliation from './pages/Reconciliation.jsx'

export const GITHUB_URL = 'https://github.com/yash-602/ledgerpay'

const TABS = [
  { id: 'overview', label: 'Overview', component: Overview },
  { id: 'accounts', label: 'Accounts', component: Accounts },
  { id: 'transfers', label: 'Transfers', component: Transfers },
  { id: 'payments', label: 'Payments', component: Payments },
  { id: 'webhooks', label: 'Webhooks', component: Webhooks },
  { id: 'risk', label: 'Risk', component: Risk },
  { id: 'reconciliation', label: 'Reconciliation', component: Reconciliation },
]

export default function App() {
  const [tab, setTab] = useState(() => window.location.hash.slice(1) || 'overview')
  useEffect(() => {
    const onHash = () => setTab(window.location.hash.slice(1) || 'overview')
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])
  const accounts = useData(() => api.get('/api/accounts'), { interval: 10000 })
  const total = useData(() => api.get('/api/ledger/total'), { interval: 5000 })

  const ctx = useMemo(() => {
    const list = accounts.data ?? []
    return {
      accounts: list,
      accountsById: Object.fromEntries(list.map((a) => [a.id, a])),
      reloadAccounts: accounts.reload,
      reloadAll: () => {
        accounts.reload()
        total.reload()
      },
    }
  }, [accounts.data, accounts.reload, total.reload])

  const select = (id) => {
    setTab(id)
    window.location.hash = id
  }

  const Page = (TABS.find((t) => t.id === tab) ?? TABS[0]).component
  const ledger = total.data

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <div className="logo">L</div>
          <div>
            <div className="brand-name">LedgerPay</div>
            <div className="brand-tag">Payments on a double-entry ledger</div>
          </div>
        </div>
        <div className="topbar-right">
          {ledger && (
            <span className={`health ${ledger.balanced ? 'health-ok' : 'health-bad'}`}
                  title="Sum of every ledger entry. It must always be exactly zero.">
              {ledger.balanced ? 'Ledger balanced' : 'Ledger out of balance'} · Σ = {ledger.total}
            </span>
          )}
          <a href="/swagger-ui.html" target="_blank" rel="noreferrer">API docs</a>
          <a href={GITHUB_URL} target="_blank" rel="noreferrer">GitHub</a>
        </div>
      </header>

      <nav className="tabs">
        {TABS.map((t) => (
          <button key={t.id} className={t.id === tab ? 'tab active' : 'tab'} onClick={() => select(t.id)}>
            {t.label}
          </button>
        ))}
      </nav>

      <main className="content">
        {accounts.error && !accounts.data ? (
          <div className="notice notice-bad">
            Could not reach the API. If this is the hosted demo, the free server may be waking up; retry in 30 seconds.
          </div>
        ) : (
          <Page {...ctx} />
        )}
      </main>

      <footer className="footer">
        Spring Boot · PostgreSQL · React. Amounts are stored as integer minor units (paise).
      </footer>
    </div>
  )
}
