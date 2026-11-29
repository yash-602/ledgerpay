import { useEffect, useState } from 'react'
import { api, newKey, sleep, traced } from '../api.js'
import { Amount, Badge, Notice, ResponseLine, Takeaways, TraceTimeline } from '../components.jsx'
import { formatMoney, parseMoney } from '../money.js'

const STEPS = [
  'Your sandbox',
  'Create a payment',
  'Authorize',
  'Capture',
  'Webhooks',
  'Refund',
  'Reconcile',
  'Money trail',
]

export default function Walkthrough({ sb }) {
  const { sandbox, balances, names, refresh } = sb
  const [reached, setReached] = useState(0)
  const [view, setView] = useState(0)
  const [busy, setBusy] = useState(false)
  const [payment, setPayment] = useState(null)
  const [results, setResults] = useState({})
  const [amount, setAmount] = useState('249.00')
  const [refundAmount, setRefundAmount] = useState('')

  if (!sandbox) return null
  const you = sandbox.accounts.customer.account
  const merchant = sandbox.accounts.merchant.account

  const advance = (next) => {
    setReached((r) => Math.max(r, next))
    setView(next)
  }

  const run = async (stepIndex, fn) => {
    setBusy(true)
    try {
      const res = await fn()
      setResults((r) => ({ ...r, [stepIndex]: res }))
      await refresh()
      return res
    } finally {
      setBusy(false)
    }
  }

  const restart = () => {
    setPayment(null)
    setResults({})
    setRefundAmount('')
    setReached(1)
    setView(1)
  }

  const step = {
    0: (
      <StepBody
        lead="Before anything happens, here is your private sandbox. Money only ever enters it through the ledger: your starting balances came from deposits that debited EXTERNAL_BANK."
        notes={[
          <>Every money movement is a <strong>journal transaction</strong> whose entries sum to exactly zero.</>,
          <><code>EXTERNAL_BANK</code> stands for real banks outside the system, <code>PAYMENT_HOLDS</code> holds reserved but uncaptured money, and <code>FEES_REVENUE</code> collects the platform's 2% fee.</>,
          <>Because those system accounts are inside the ledger too, the sum of every entry ever written is always 0 (shown top right).</>,
        ]}
      >
        <button onClick={() => advance(1)}>Start: create a payment →</button>
      </StepBody>
    ),
    1: (
      <StepBody
        lead={`${merchant.name} asks to be paid. This creates a payment record only: no customer is involved yet, so no money can move.`}
        result={results[1]}
        notes={results[1] && [
          'The Idempotency-Key was claimed in the same transaction, so a retried click could never create a second payment.',
          'Status is CREATED and the ledger is untouched: creating a payment is not the same as moving money.',
          'A payment.created event was written to the outbox table in the same transaction. It is delivered later, after commit.',
        ]}
      >
        {!payment ? (
          <div className="form-row">
            <label>Amount (₹)<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
            <button disabled={busy || !parseMoney(amount)} onClick={() => run(1, async () => {
              const res = await traced('POST', '/api/payments', {
                idempotencyKey: newKey(),
                body: { merchantAccountId: merchant.id, amount: parseMoney(amount), description: 'Cappuccino and croissant' },
              })
              if (res.ok) setPayment(res.result)
              return res
            })}>Create payment</button>
          </div>
        ) : (
          <button onClick={() => advance(2)}>Next: authorize →</button>
        )}
      </StepBody>
    ),
    2: (
      <StepBody
        lead={`You pay ${payment ? formatMoney(payment.amount) : ''}. Like a card payment, authorization only reserves the money: it moves from your account into PAYMENT_HOLDS, and the merchant gets nothing yet.`}
        result={results[2]}
        notes={results[2]?.ok && [
          'The risk engine ran first and recorded its decision, before any money moved.',
          'Both account rows were locked with SELECT ... FOR UPDATE, always in ascending id order, which is what makes deadlocks impossible.',
          'Your balance was re-read under the lock and checked before writing, so two payments racing could never overdraw you.',
          'Two entries were written (you −, PAYMENT_HOLDS +). They sum to zero.',
        ]}
      >
        {payment && payment.status === 'CREATED' ? (
          <button disabled={busy} onClick={() => run(2, async () => {
            const res = await traced('POST', `/api/payments/${payment.id}/authorize`, { body: { customerAccountId: you.id } })
            if (res.ok) setPayment(res.result)
            return res
          })}>Pay as You</button>
        ) : payment?.status === 'FAILED' ? (
          <Notice tone="bad">The risk engine declined this payment. Start over with a smaller amount.</Notice>
        ) : (
          <button onClick={() => advance(3)}>Next: capture →</button>
        )}
      </StepBody>
    ),
    3: (
      <StepBody
        lead={`${merchant.name} ships the order and captures the payment. The held money moves to the merchant, and the platform keeps a 2% fee.`}
        result={results[3]}
        notes={results[3]?.ok && [
          'The fee was computed with integer basis points, (amount × 200 + 5000) / 10000, so there is no floating-point error.',
          'One journal transaction with three entries: PAYMENT_HOLDS −, merchant +, FEES_REVENUE +. Still sums to zero.',
          'The state machine checked AUTHORIZED → CAPTURED was allowed before touching money. A second capture would be rejected.',
        ]}
      >
        {payment?.status === 'AUTHORIZED' ? (
          <button disabled={busy} onClick={() => run(3, async () => {
            const res = await traced('POST', `/api/payments/${payment.id}/capture`)
            if (res.ok) setPayment(res.result)
            return res
          })}>Capture as {merchant.name}</button>
        ) : (
          <button onClick={() => advance(4)}>Next: see the webhooks →</button>
        )}
      </StepBody>
    ),
    4: <WebhookStep merchant={merchant} onNext={() => advance(5)} />,
    5: (
      <StepBody
        lead="The customer returns part of the order. Refunds can be partial: money comes back from the merchant, and the platform returns its fee in proportion."
        result={results[5]}
        notes={results[5]?.ok && [
          'Fee share = fee × refund / amount. The final refund returns whatever fee is left, so rounding can never leave a paisa behind.',
          'A refund is a new journal transaction. Nothing earlier is edited or deleted: the ledger is append-only.',
        ]}
      >
        {payment && payment.refundableAmount > 0 && !results[5] ? (
          <div className="form-row">
            <label>Refund (₹)
              <input placeholder={formatMoney(Math.floor(payment.amount / 2)).slice(1)} value={refundAmount}
                     onChange={(e) => setRefundAmount(e.target.value)} inputMode="decimal" />
            </label>
            <button disabled={busy} onClick={() => run(5, async () => {
              const minor = parseMoney(refundAmount) ?? Math.floor(payment.amount / 2)
              const res = await traced('POST', `/api/payments/${payment.id}/refunds`, { idempotencyKey: newKey(), body: { amount: minor } })
              if (res.ok) setPayment(res.result)
              return res
            })}>Refund</button>
            <button className="secondary" onClick={() => advance(6)}>Skip</button>
          </div>
        ) : (
          <button onClick={() => advance(6)}>Next: reconcile →</button>
        )}
      </StepBody>
    ),
    6: <ReconcileStep onNext={() => advance(7)} />,
    7: <MoneyTrail payment={payment} names={names} onRestart={restart} />,
  }[view]

  return (
    <div className="walkthrough">
      <BalanceStrip sb={sb} />
      <div className="wt-layout">
        <nav className="stepper">
          {STEPS.map((title, i) => (
            <button key={title} disabled={i > reached}
                    className={`stepper-item ${i === view ? 'active' : ''} ${i < reached ? 'done' : ''}`}
                    onClick={() => setView(i)}>
              <span className="stepper-num">{i < reached ? '✓' : i + 1}</span>{title}
            </button>
          ))}
        </nav>
        <section className="wt-content">
          <h2>{view + 1}. {STEPS[view]}</h2>
          {step}
        </section>
      </div>
    </div>
  )
}

function StepBody({ lead, notes, result, children }) {
  return (
    <>
      <p className="lead">{lead}</p>
      {!result && notes && <Takeaways items={notes} />}
      <div className="actions">{children}</div>
      {result && (
        <div className="result">
          <ResponseLine res={result} />
          {!result.ok && <Notice tone="bad">{result.result?.detail ?? 'Request failed'}</Notice>}
          <h3>What the server did</h3>
          <TraceTimeline trace={result.trace} />
          {notes && <><h3>What to notice</h3><Takeaways items={notes} /></>}
        </div>
      )}
    </>
  )
}

export function BalanceStrip({ sb }) {
  const { sandbox, balances, reset } = sb
  return (
    <div className="balance-strip">
      <span className="muted small">Your private sandbox</span>
      {Object.values(sandbox.accounts).map(({ account }) => (
        <span key={account.id} className="balance-chip">
          {account.name}<Amount value={balances[account.id] ?? account.balance} />
        </span>
      ))}
      <button className="link small" onClick={reset}>Reset sandbox</button>
    </div>
  )
}

function WebhookStep({ merchant, onNext }) {
  const [deliveries, setDeliveries] = useState([])
  const [received, setReceived] = useState([])

  useEffect(() => {
    let stop = false
    ;(async () => {
      for (let i = 0; i < 30 && !stop; i++) {
        const [d, r] = await Promise.all([
          api.get(`/api/webhooks/deliveries?accountId=${merchant.id}`),
          api.get('/demo/webhooks/received'),
        ])
        if (stop) return
        setDeliveries(d)
        const ids = new Set(d.map((x) => x.id))
        setReceived(r.filter((x) => ids.has(x.deliveryId)))
        if (d.length > 0 && d.every((x) => x.status !== 'PENDING')) return
        await sleep(2000)
      }
    })()
    return () => {
      stop = true
    }
  }, [merchant.id])

  return (
    <>
      <p className="lead">
        Every state change wrote an event into the outbox table, inside the same transaction as the money movement. A
        background dispatcher now sends them to {merchant.name}'s server, signed with HMAC-SHA256, and retries with
        exponential backoff if the server fails.
      </p>
      <table className="plain">
        <thead><tr><th>Event</th><th>Status</th><th>Attempts</th><th>Merchant server replied</th><th>Signature verified</th></tr></thead>
        <tbody>
          {deliveries.map((d) => {
            const r = received.filter((x) => x.deliveryId === d.id).at(0)
            return (
              <tr key={d.id}>
                <td><code>{d.eventType}</code></td>
                <td><Badge tone={d.status === 'DELIVERED' ? 'good' : d.status === 'FAILED' ? 'bad' : 'info'}>{d.status}</Badge></td>
                <td>{d.attempts}</td>
                <td>{d.lastResponseStatus ? `HTTP ${d.lastResponseStatus}` : 'waiting...'}</td>
                <td>{r ? (r.signatureValid ? <Badge tone="good">valid</Badge> : <Badge tone="bad">invalid</Badge>) : '-'}</td>
              </tr>
            )
          })}
          {deliveries.length === 0 && <tr><td colSpan="5" className="muted">Waiting for the dispatcher...</td></tr>}
        </tbody>
      </table>
      <h3>What to notice</h3>
      <Takeaways items={[
        'Delivery happens after commit and outside any database transaction, so a slow merchant can never hold locks or slow down payments.',
        <>The signature is <code>HMAC-SHA256(secret, timestamp + "." + body)</code>. The receiver recomputes it and compares in constant time; the timestamp blocks replays of old webhooks.</>,
        'Delivery is at-least-once: each event has a unique id so the merchant can ignore duplicates. See "Merchant server down" in the Failure lab for retries.',
      ]} />
      <div className="actions"><button onClick={onNext}>Next: refund →</button></div>
    </>
  )
}

function ReconcileStep({ onNext }) {
  const [run, setRun] = useState(null)
  const [busy, setBusy] = useState(false)
  return (
    <>
      <p className="lead">
        How do you know the books are actually right? A reconciliation job re-derives everything from the raw ledger
        entries and checks the invariants. In production it runs every night; here you can run it now, over the whole
        system including every visitor's sandbox.
      </p>
      <div className="actions">
        {!run ? (
          <button disabled={busy} onClick={async () => {
            setBusy(true)
            try { setRun((await api.post('/api/reconciliation/runs')).data) } finally { setBusy(false) }
          }}>Run reconciliation</button>
        ) : <button onClick={onNext}>Next: the money trail →</button>}
      </div>
      {run && (
        <div className="result">
          <Notice tone={run.status === 'PASSED' ? 'good' : 'bad'}>{run.summary}</Notice>
          <table className="plain">
            <tbody>
              {run.details.checks.map((c) => (
                <tr key={c.name}>
                  <td><Badge tone={c.passed ? 'good' : 'bad'}>{c.passed ? 'PASS' : 'FAIL'}</Badge></td>
                  <td><code>{c.name}</code></td>
                  <td className="small muted">{c.detail}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <Takeaways items={[
            'The cached balance on each account is a speed optimisation; the entries are the source of truth, and this proves the two agree.',
            'If a bug or a manual SQL edit ever changed a balance without a ledger entry, this check would name the exact account.',
          ]} />
        </div>
      )}
    </>
  )
}

function MoneyTrail({ payment, names, onRestart }) {
  const [detail, setDetail] = useState(null)
  useEffect(() => {
    if (payment) api.get(`/api/payments/${payment.id}`).then(setDetail)
  }, [payment])

  if (!payment) return <p className="lead">Create a payment first.</p>
  if (!detail) return <p className="muted">Loading...</p>

  const net = {}
  detail.ledgerTransactions.forEach((t) => t.entries.forEach((e) => {
    net[e.accountId] = (net[e.accountId] ?? 0) + e.amount
  }))
  const total = Object.values(net).reduce((a, b) => a + b, 0)

  return (
    <>
      <p className="lead">
        Everything this payment did, straight from the ledger: {detail.ledgerTransactions.length} journal transactions,
        each balanced on its own. Add them up per account and you get the payment's net effect.
      </p>
      <div className="trail">
        {detail.ledgerTransactions.map((t) => (
          <div key={t.id} className="trail-txn">
            <Badge tone="info">{t.type.replaceAll('_', ' ')}</Badge>
            <ul>
              {t.entries.map((e) => (
                <li key={e.id}><span>{names[e.accountId] ?? e.accountId.slice(0, 8)}</span><Amount value={e.amount} signed /></li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      <h3>Net effect of this payment</h3>
      <table className="plain">
        <tbody>
          {Object.entries(net).map(([id, v]) => (
            <tr key={id}><td>{names[id] ?? id.slice(0, 8)}</td><td className="right"><Amount value={v} signed /></td></tr>
          ))}
          <tr className="total-row"><td>Total</td><td className="right">{total === 0 ? '0 ✓' : total}</td></tr>
        </tbody>
      </table>
      <div className="actions">
        <button onClick={onRestart}>Run another payment</button>
      </div>
    </>
  )
}
