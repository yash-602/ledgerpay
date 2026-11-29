import { useState } from 'react'
import { api } from '../api.js'
import { Badge, Card, Notice, useAction, useData } from '../components.jsx'
import { formatTime } from '../money.js'

export default function Reconciliation() {
  const runs = useData(() => api.get('/api/reconciliation/runs?limit=15'))
  const [latest, setLatest] = useState(null)
  const [csv, setCsv] = useState('')
  const action = useAction()

  const runChecks = () => action.run(async () => {
    const res = await api.post('/api/reconciliation/runs')
    setLatest(res.data)
    runs.reload()
    return res.data
  }, (r) => r.summary)

  const load = async (discrepancies) => setCsv(await api.get(`/api/reconciliation/sample-statement?discrepancies=${discrepancies}`))

  const reconcile = () => action.run(async () => {
    const res = await api.post('/api/reconciliation/bank-statement', csv, { text: true })
    setLatest(res.data)
    runs.reload()
    return res.data
  }, (r) => r.summary)

  return (
    <>
      <div className="grid-2">
        <Card title="Ledger self-check" subtitle="Also runs automatically every night at 02:00.">
          <ul className="flow">
            <li>The sum of every entry in the ledger is exactly 0</li>
            <li>Every journal transaction is balanced on its own</li>
            <li>Every cached balance equals the sum of that account’s entries</li>
            <li><code>PAYMENT_HOLDS</code> equals the total of authorized, uncaptured payments</li>
            <li>No customer balance is negative</li>
          </ul>
          <button disabled={action.busy} onClick={runChecks}>Run ledger checks</button>
        </Card>
        <Card title="Bank statement matching" subtitle="Compare our deposits and withdrawals with the bank’s file, by bank reference.">
          <div className="row">
            <button className="secondary" onClick={() => load(false)}>Load matching statement</button>
            <button className="secondary" onClick={() => load(true)}>Load statement with discrepancies</button>
          </div>
          <textarea rows="8" value={csv} onChange={(e) => setCsv(e.target.value)} placeholder="reference,type,amount" />
          <button disabled={action.busy || !csv.trim()} onClick={reconcile}>Reconcile</button>
        </Card>
      </div>

      <Notice result={action.result} />
      {latest && <RunDetail run={latest} />}

      <Card title="History">
        <table>
          <thead><tr><th>Type</th><th>Status</th><th>Summary</th><th>Finished</th></tr></thead>
          <tbody>
            {(runs.data ?? []).map((r) => (
              <tr key={r.id} className="clickable" onClick={() => setLatest(r)}>
                <td>{r.type.replace('_', ' ')}</td>
                <td><Badge value={r.status} /></td>
                <td>{r.summary}</td>
                <td className="muted nowrap">{formatTime(r.finishedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  )
}

function RunDetail({ run }) {
  const d = run.details
  return (
    <Card title={`Report: ${run.type.replace('_', ' ')}`} actions={<Badge value={run.status} />}>
      {d.checks && (
        <table>
          <tbody>
            {d.checks.map((c) => (
              <tr key={c.name}>
                <td><Badge value={c.passed ? 'PASSED' : 'FAILED'} /></td>
                <td><code>{c.name}</code></td>
                <td className="small">{c.detail}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {d.matched !== undefined && (
        <div className="recon">
          <p><strong>{d.matched}</strong> lines matched.</p>
          <Discrepancies title="Amount mismatches" rows={d.amountMismatches.map((m) => `${m.reference}: ledger ${m.ledgerAmount}, bank ${m.bankAmount}`)} />
          <Discrepancies title="At the bank but missing in our ledger" rows={d.missingInLedger.map((l) => `${l.reference} ${l.type} ${l.amount}`)} />
          <Discrepancies title="In our ledger but missing at the bank" rows={d.missingInBank} />
        </div>
      )}
    </Card>
  )
}

function Discrepancies({ title, rows }) {
  return (
    <div>
      <h3>{title} ({rows.length})</h3>
      {rows.length === 0 ? <p className="muted small">None</p> : (
        <ul className="mono small">{rows.map((r) => <li key={r}>{r}</li>)}</ul>
      )}
    </div>
  )
}
