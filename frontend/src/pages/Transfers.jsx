import { useState } from 'react'
import { api, ApiError, newKey } from '../api.js'
import { AccountSelect, Badge, Card, EntryList } from '../components.jsx'
import { formatMoney, parseMoney } from '../money.js'

export default function Transfers({ accounts, accountsById, reloadAll }) {
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [amount, setAmount] = useState('250')
  const [note, setNote] = useState('')
  const [key, setKey] = useState(newKey)
  const [busy, setBusy] = useState(false)
  const [log, setLog] = useState([])

  const minor = parseMoney(amount)
  const currency = accountsById[from]?.currency ?? 'INR'

  const send = async () => {
    setBusy(true)
    const body = { fromAccountId: from, toAccountId: to, amount: minor, note }
    try {
      const res = await api.post('/api/wallet/transfers', body, { idempotencyKey: key })
      setLog((l) => [{ key, ok: true, replayed: res.replayed, status: res.status, data: res.data }, ...l])
    } catch (e) {
      const err = e instanceof ApiError ? e : new ApiError(0, { detail: e.message })
      setLog((l) => [{ key, ok: false, status: err.status, error: err }, ...l])
    } finally {
      setBusy(false)
      reloadAll()
    }
  }

  return (
    <div className="grid-2">
      <Card title="Send money" subtitle="Peer-to-peer transfer between two customer accounts.">
        <div className="form">
          <label>From<AccountSelect accounts={accounts} value={from} onChange={setFrom} /></label>
          <label>To<AccountSelect accounts={accounts} value={to} onChange={setTo}
                                  filter={(a) => a.type === 'USER' && a.id !== from} /></label>
          <label>Amount<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
          <label>Note<input value={note} onChange={(e) => setNote(e.target.value)} placeholder="optional" maxLength={140} /></label>
          <label>Idempotency-Key
            <div className="key-row">
              <code className="key">{key}</code>
              <button type="button" className="secondary" onClick={() => setKey(newKey())}>New key</button>
            </div>
          </label>
          <div className="row">
            <button disabled={busy || !from || !to || !minor} onClick={send}>Send {minor ? formatMoney(minor, currency) : ''}</button>
          </div>
        </div>
        <div className="explain">
          <strong>Try idempotency:</strong> press <em>Send</em> twice without generating a new key. The second response is
          replayed from storage (<code>Idempotent-Replayed: true</code>) and no money moves again, which is exactly what
          happens when a mobile app retries after a network timeout.
          <br /><strong>Try the risk engine:</strong> send more than 5 transfers from one account within a minute, or more
          than ₹50,000 at once.
        </div>
      </Card>

      <Card title="Responses" subtitle="Newest first">
        {log.length === 0 && <p className="muted">No requests yet.</p>}
        {log.map((r, i) => (
          <div key={i} className={`response ${r.ok ? 'ok' : 'err'}`}>
            <div className="response-head">
              <span className="mono">HTTP {r.status}</span>
              {r.ok && <Badge value={r.replayed ? 'REPLAYED' : 'EXECUTED'} tone={r.replayed ? 'warn' : 'good'} />}
              {r.data?.risk && <Badge value={r.data.risk.decision} />}
              <span className="muted small mono">key {r.key.slice(0, 8)}</span>
            </div>
            {r.ok ? (
              <EntryList entries={r.data.transaction.entries} accountsById={accountsById}
                         currency={accountsById[r.data.transaction.entries[0].accountId]?.currency} />
            ) : (
              <div className="small">
                {r.error.message}
                {r.error.problem?.risk && <div className="muted">Risk score {r.error.problem.risk.score}</div>}
              </div>
            )}
          </div>
        ))}
      </Card>
    </div>
  )
}
