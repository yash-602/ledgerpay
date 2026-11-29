import { useState } from 'react'
import { api } from '../api.js'
import { AccountSelect, Badge, Card, Notice, useAction, useData } from '../components.jsx'
import { formatTime, shortId } from '../money.js'

export default function Webhooks({ accounts, accountsById }) {
  const endpoints = useData(() => api.get('/api/webhooks/endpoints'), { interval: 5000 })
  const deliveries = useData(() => api.get('/api/webhooks/deliveries?limit=40'), { interval: 3000 })
  const received = useData(() => api.get('/demo/webhooks/received'), { interval: 3000 })
  const [merchant, setMerchant] = useState('')
  const [flaky, setFlaky] = useState(false)
  const [secret, setSecret] = useState(null)
  const action = useAction()

  const url = `${window.location.origin}/demo/webhooks/receive${flaky ? '?failTimes=2' : ''}`

  const register = () => action.run(async () => {
    const res = await api.post('/api/webhooks/endpoints', { accountId: merchant, url })
    setSecret(res.data.secret)
    endpoints.reload()
  }, 'Endpoint registered. Payment events for this merchant will now be delivered.')

  const reloadAll = () => { deliveries.reload(); received.reload() }

  return (
    <>
      <div className="grid-2">
        <Card title="Register a webhook endpoint"
              subtitle="Merchants get an HTTP callback whenever one of their payments changes state.">
          <div className="form">
            <label>Merchant<AccountSelect accounts={accounts} value={merchant} onChange={setMerchant} /></label>
            <label>URL<input value={url} readOnly /></label>
            <label className="check">
              <input type="checkbox" checked={flaky} onChange={(e) => setFlaky(e.target.checked)} />
              Simulate a flaky server (fails the first 2 attempts) to watch retries with backoff
            </label>
            <button disabled={action.busy || !merchant} onClick={register}>Register endpoint</button>
          </div>
          <Notice result={action.result} />
          {secret && (
            <div className="explain">
              Signing secret (shown once): <code className="key">{secret}</code>
            </div>
          )}
        </Card>
        <Card title="How delivery works">
          <ol className="flow">
            <li>The event row is written in the <strong>same database transaction</strong> as the payment change (transactional outbox).</li>
            <li>A background dispatcher POSTs it, signed with <code>HMAC-SHA256(secret, timestamp + "." + body)</code>.</li>
            <li>Non-2xx or timeout → retried with exponential backoff and jitter (5s, 10s, 20s, ...) up to 8 attempts.</li>
            <li>The receiver checks the signature and rejects timestamps older than 5 minutes (replay protection).</li>
          </ol>
          <button className="secondary" onClick={async () => { await api.post('/api/webhooks/dispatch'); reloadAll() }}>
            Dispatch now
          </button>
        </Card>
      </div>

      <Card title="Endpoints">
        <table>
          <thead><tr><th>Merchant</th><th>URL</th><th>Secret</th><th>Status</th></tr></thead>
          <tbody>
            {(endpoints.data ?? []).map((e) => (
              <tr key={e.id}>
                <td>{accountsById[e.accountId]?.name ?? shortId(e.accountId)}</td>
                <td className="mono small">{e.url}</td>
                <td className="mono small">{e.secret}</td>
                <td><Badge value={e.active ? 'ACTIVE' : 'INACTIVE'} tone={e.active ? 'good' : 'neutral'} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>

      <div className="grid-2">
        <Card title="Outbox deliveries" subtitle="What the platform sent">
          <table>
            <thead><tr><th>Event</th><th>Status</th><th>Attempts</th><th>Last result</th></tr></thead>
            <tbody>
              {(deliveries.data ?? []).map((d) => (
                <tr key={d.id}>
                  <td>{d.eventType}<div className="muted small">{formatTime(d.createdAt)}</div></td>
                  <td><Badge value={d.status} />
                    {d.status === 'PENDING' && d.attempts > 0 &&
                      <div className="muted small">next {formatTime(d.nextAttemptAt)}</div>}
                  </td>
                  <td>{d.attempts}</td>
                  <td className="small">
                    {d.lastResponseStatus ? `HTTP ${d.lastResponseStatus}` : '-'}
                    {d.lastError && <div className="muted">{d.lastError}</div>}
                    {d.status === 'FAILED' && (
                      <button className="secondary" onClick={async () => { await api.post(`/api/webhooks/deliveries/${d.id}/retry`); reloadAll() }}>
                        Retry
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
        <Card title="Demo merchant server" subtitle="What the receiver got, and whether the signature verified">
          <table>
            <thead><tr><th>Event</th><th>Signature</th><th>Replied</th></tr></thead>
            <tbody>
              {(received.data ?? []).map((r, i) => (
                <tr key={i}>
                  <td>{r.eventType}<div className="muted small">{formatTime(r.receivedAt)}</div></td>
                  <td><Badge value={r.signatureValid ? 'VALID' : 'INVALID'} tone={r.signatureValid ? 'good' : 'bad'} /></td>
                  <td><Badge value={`HTTP ${r.respondedWith}`} tone={r.respondedWith === 200 ? 'good' : 'bad'} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      </div>
    </>
  )
}
