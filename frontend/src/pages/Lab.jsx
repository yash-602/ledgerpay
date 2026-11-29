import { useState } from 'react'
import { api, newKey, sleep, traced } from '../api.js'
import { Amount, Badge, Notice, ResponseLine, Takeaways, TraceTimeline } from '../components.jsx'
import { formatMoney, formatTime } from '../money.js'

/** Every scenario creates its own fresh accounts, so runs never interfere with each other. */
async function makeAccount(name, deposit, webhookFailTimes = null) {
  const res = await api.post('/api/sandbox/accounts', { name, deposit, webhookFailTimes })
  return { ...res.data.account, webhookEndpointId: res.data.webhookEndpointId }
}

const balanceOf = async (id) => (await api.get(`/api/accounts/${id}`)).balance

const transfer = (from, to, amount, key = newKey()) =>
  traced('POST', '/api/wallet/transfers', { idempotencyKey: key, body: { fromAccountId: from.id, toAccountId: to.id, amount } })

async function paidPayment(customer, merchant, amount, description) {
  const created = await api.post('/api/payments', { merchantAccountId: merchant.id, amount, description }, { idempotencyKey: newKey() })
  await api.post(`/api/payments/${created.data.id}/authorize`, { customerAccountId: customer.id })
  return created.data
}

const SCENARIOS = [
  {
    id: 'double-click',
    title: 'Double-click on "Pay"',
    tag: 'Idempotency',
    problem: 'A user double-clicks, or a mobile app retries after a timeout. Two identical requests arrive at the same moment.',
    run: async () => {
      const a = await makeAccount('Buyer', 100_000)
      const b = await makeAccount('Seller', 0)
      const key = newKey()
      const [r1, r2] = await Promise.all([transfer(a, b, 10_000, key), transfer(a, b, 10_000, key)])
      return { a, b, responses: [r1, r2], balanceA: await balanceOf(a.id), balanceB: await balanceOf(b.id) }
    },
    View: ({ out }) => (
      <>
        <Verdict ok={out.balanceB === 10_000}>
          Two requests, same Idempotency-Key: ₹100 moved exactly once. Buyer ₹1,000 → {formatMoney(out.balanceA)}, Seller {formatMoney(out.balanceB)}.
        </Verdict>
        <SideBySide responses={out.responses} labels={['Request 1', 'Request 2']} />
        <Takeaways items={[
          'One request claimed the key by inserting it under a UNIQUE constraint. The other either replayed the stored response or got 409 "in progress", depending on timing.',
          'The key, the money movement and the stored response commit in one transaction, so there is no moment where money moved but the key was not saved.',
        ]} />
      </>
    ),
  },
  {
    id: 'race',
    title: 'Two withdrawals racing',
    tag: 'Row locking',
    problem: 'A wallet holds ₹1,000. Two ₹700 withdrawals arrive at the same instant. Without locking, both read ₹1,000 and both succeed.',
    run: async () => {
      const w = await makeAccount('Shared wallet', 100_000)
      const withdraw = () => traced('POST', '/api/wallet/withdrawals', { idempotencyKey: newKey(), body: { accountId: w.id, amount: 70_000 } })
      const responses = await Promise.all([withdraw(), withdraw()])
      return { responses, balance: await balanceOf(w.id) }
    },
    View: ({ out }) => (
      <>
        <Verdict ok={out.balance === 30_000 && out.responses.filter((r) => r.ok).length === 1}>
          Exactly one withdrawal succeeded. Final balance {formatMoney(out.balance)}, never negative.
        </Verdict>
        <SideBySide responses={out.responses} labels={['Withdrawal A', 'Withdrawal B']} />
        <Takeaways items={[
          'Both requests asked for the same row lock (SELECT ... FOR UPDATE). The second one waited until the first committed.',
          'The loser then read the new balance (₹300) under its lock, failed the funds check, and rolled back with nothing written.',
          'Locks are always taken in ascending account-id order, so transfers in opposite directions cannot deadlock.',
        ]} />
      </>
    ),
  },
  {
    id: 'card-testing',
    title: 'Card-testing attack',
    tag: 'Fraud: velocity',
    problem: 'A stolen account fires many tiny payments in seconds to test whether it works before cashing out.',
    run: async () => {
      const a = await makeAccount('Compromised account', 50_000)
      const b = await makeAccount('Mule account', 0)
      const attempts = []
      for (let i = 1; i <= 7; i++) attempts.push(await transfer(a, b, 100))
      return { attempts, received: await balanceOf(b.id) }
    },
    View: ({ out }) => <RiskTable attempts={out.attempts} amounts={out.attempts.map(() => 100)}
      verdict={`${out.attempts.filter((r) => r.ok).length} went through, ${out.attempts.filter((r) => !r.ok).length} were declined. The mule received ${formatMoney(out.received)}.`}
      notes={[
        'The velocity rule counts risk-checked attempts in the last 60 seconds, including declined ones, so hammering the API only keeps you blocked.',
        'A decline is a committed business outcome: the decision is stored for audit, and no money moves.',
      ]} />,
  },
  {
    id: 'amounts',
    title: 'Unusual and oversized amounts',
    tag: 'Fraud: anomaly + limit',
    problem: 'An account that usually spends ₹100 suddenly sends ₹6,000, then tries ₹60,000.',
    run: async () => {
      const a = await makeAccount('Regular spender', 1_000_000)
      const b = await makeAccount('Shop', 0)
      const amounts = [10_000, 10_000, 10_000, 600_000, 6_000_000]
      const attempts = []
      for (const amt of amounts) attempts.push(await transfer(a, b, amt))
      return { attempts, amounts }
    },
    View: ({ out }) => <RiskTable attempts={out.attempts} amounts={out.amounts}
      verdict="Normal payments approved, the 60x jump flagged for review but allowed, and the ₹60,000 attempt declined outright."
      notes={[
        'ANOMALY compares the amount with this account\'s recent average and returns REVIEW: allowed, but flagged for a human.',
        'AMOUNT_LIMIT is a hard rule that returns DECLINE before the balance is even looked at.',
        'Rules are a pure function (facts in, decision out), so each one is unit-tested in milliseconds.',
      ]} />,
  },
  {
    id: 'merchant-down',
    title: 'Merchant server down',
    tag: 'Webhook retries',
    problem: "A merchant's server returns HTTP 500 twice before it recovers. Payment notifications must not be lost.",
    long: true,
    run: async (onProgress) => {
      const m = await makeAccount('Flaky store', 0, 2)
      const c = await makeAccount('Customer', 100_000)
      const p = await paidPayment(c, m, 5_000, 'Notebook')
      await api.post(`/api/payments/${p.id}/capture`)
      let deliveries = []
      for (let i = 0; i < 40; i++) {
        deliveries = await api.get(`/api/webhooks/deliveries?accountId=${m.id}`)
        const received = await api.get('/demo/webhooks/received')
        onProgress({ deliveries, received, done: false })
        if (deliveries.length >= 3 && deliveries.every((d) => d.status !== 'PENDING')) break
        await sleep(2000)
      }
      return { deliveries, received: await api.get('/demo/webhooks/received'), done: true }
    },
    View: ({ out }) => <DeliveryView out={out} />,
  },
  {
    id: 'double-capture',
    title: 'Capturing the same payment twice',
    tag: 'State machine + optimistic lock',
    problem: 'Two workers both try to capture the same authorized payment at the same moment.',
    run: async () => {
      const c = await makeAccount('Customer', 100_000)
      const m = await makeAccount('Merchant', 0)
      const p = await paidPayment(c, m, 20_000, 'Headphones')
      const responses = await Promise.all([
        traced('POST', `/api/payments/${p.id}/capture`),
        traced('POST', `/api/payments/${p.id}/capture`),
      ])
      return { responses, merchant: await balanceOf(m.id) }
    },
    View: ({ out }) => (
      <>
        <Verdict ok={out.responses.filter((r) => r.ok).length === 1 && out.merchant === 19_600}>
          One capture succeeded, the other got HTTP 409. The merchant was paid once: {formatMoney(out.merchant)} (₹200 minus the 2% fee).
        </Verdict>
        <SideBySide responses={out.responses} labels={['Capture A', 'Capture B']} />
        <Takeaways items={[
          'If the second request arrives after the first commits, the state machine rejects CAPTURED → CAPTURED before any money moves.',
          'If both read AUTHORIZED at the same time, the payment row\'s @Version check fails for the second one, and its whole transaction, ledger entries included, rolls back.',
        ]} />
      </>
    ),
  },
  {
    id: 'refund-rounding',
    title: 'Partial refunds on an awkward amount',
    tag: 'Money math',
    problem: 'A ₹100.01 payment (2% fee = ₹2.00) is refunded in three parts. Rounding each fee share could leave a paisa behind.',
    run: async () => {
      const c = await makeAccount('Customer', 100_000)
      const m = await makeAccount('Merchant', 0)
      const p = await paidPayment(c, m, 10_001, 'Odd amount')
      await api.post(`/api/payments/${p.id}/capture`)
      const rows = []
      let feeBefore = 0
      for (const amount of [3_333, 3_333, 3_335]) {
        const res = await traced('POST', `/api/payments/${p.id}/refunds`, { idempotencyKey: newKey(), body: { amount } })
        const feeShare = res.result.feeRefunded - feeBefore
        feeBefore = res.result.feeRefunded
        rows.push({ amount, feeShare, fromMerchant: amount - feeShare, status: res.result.status, res })
      }
      const final = (await api.get(`/api/payments/${p.id}`)).payment
      return { rows, final, merchant: await balanceOf(m.id), customer: await balanceOf(c.id) }
    },
    View: ({ out }) => (
      <>
        <Verdict ok={out.final.feeRefunded === out.final.feeAmount && out.merchant === 0 && out.customer === 100_000}>
          Fee charged {formatMoney(out.final.feeAmount)}, fee returned {formatMoney(out.final.feeRefunded)}. Customer back to ₹1,000.00, merchant back to ₹0.00.
        </Verdict>
        <table className="plain">
          <thead><tr><th>Refund</th><th className="right">Customer gets</th><th className="right">Fee share returned</th><th className="right">Merchant pays</th><th>Status after</th></tr></thead>
          <tbody>
            {out.rows.map((r, i) => (
              <tr key={i}>
                <td>#{i + 1}{i === 2 && <span className="muted small"> (final)</span>}</td>
                <td className="right"><Amount value={r.amount} /></td>
                <td className="right"><Amount value={r.feeShare} /></td>
                <td className="right"><Amount value={r.fromMerchant} /></td>
                <td><Badge tone="warn">{r.status.replaceAll('_', ' ')}</Badge></td>
              </tr>
            ))}
          </tbody>
        </table>
        <Takeaways items={[
          'Partial refunds return fee × refund / amount, rounded down: ₹0.66 twice.',
          'The final refund returns whatever fee is left (₹0.68) instead of recalculating, so the totals always match exactly.',
          'All amounts are integers in paise; there is no floating point anywhere in the calculation.',
        ]} />
        <details><summary>Trace of the final refund</summary><TraceTimeline trace={out.rows[2].res.trace} /></details>
      </>
    ),
  },
  {
    id: 'unbalanced',
    title: 'An entry that does not balance',
    tag: 'Double-entry rules',
    problem: 'A buggy caller tries to post a journal entry where ₹1.00 leaves one account but only ₹0.99 arrives in the other.',
    run: async () => {
      const a = await makeAccount('Account A', 10_000)
      const b = await makeAccount('Account B', 0)
      const res = await traced('POST', '/api/ledger/transactions', {
        body: { description: 'Buggy posting', entries: [{ accountId: a.id, amount: -100 }, { accountId: b.id, amount: 99 }] },
      })
      return { res, total: (await api.get('/api/ledger/total')).total }
    },
    View: ({ out }) => (
      <>
        <Verdict ok={!out.res.ok && out.total === 0}>
          Rejected with HTTP {out.res.status}: "{out.res.result?.detail}". The whole ledger still sums to {out.total}.
        </Verdict>
        <ResponseLine res={out.res} />
        <TraceTimeline trace={out.res.trace} />
        <Takeaways items={[
          'Every posting goes through one service that checks: at least two entries, no zero amounts, one currency, and a sum of exactly zero.',
          'The database adds its own guard too: a CHECK constraint forbids zero-amount entries.',
        ]} />
      </>
    ),
  },
  {
    id: 'reconcile',
    title: 'Does the bank agree with us?',
    tag: 'Reconciliation',
    problem: "Compare our deposits and withdrawals with a bank statement that has one wrong amount, one missing line and one line we've never seen.",
    run: async () => {
      const ledger = (await api.post('/api/reconciliation/runs')).data
      const csv = await api.get('/api/reconciliation/sample-statement?discrepancies=true')
      const bank = (await api.post('/api/reconciliation/bank-statement', csv, { text: true })).data
      return { ledger, bank }
    },
    View: ({ out }) => {
      const d = out.bank.details
      return (
        <>
          <Verdict ok={out.ledger.status === 'PASSED' && out.bank.status === 'FAILED'}>
            Internal ledger checks: {out.ledger.summary}. Bank statement: {out.bank.summary}.
          </Verdict>
          <table className="plain">
            <tbody>
              <tr><td>Amount mismatches</td><td className="mono small">{d.amountMismatches.map((m) => `${m.reference}: ours ${m.ledgerAmount}, bank ${m.bankAmount}`).join(', ') || 'none'}</td></tr>
              <tr><td>At the bank, missing in our ledger</td><td className="mono small">{d.missingInLedger.map((l) => `${l.reference} (${l.amount})`).join(', ') || 'none'}</td></tr>
              <tr><td>In our ledger, missing at the bank</td><td className="mono small">{d.missingInBank.join(', ') || 'none'}</td></tr>
            </tbody>
          </table>
          <Takeaways items={[
            'Lines are matched on the bank reference, which is UNIQUE in our ledger.',
            'Missing in our ledger: a customer may be owed money. Missing at the bank: we credited money that never arrived, which is a loss.',
            'The internal check proves the ledger is consistent with itself; matching the statement proves it is consistent with the real world.',
          ]} />
        </>
      )
    },
  },
]

export default function Lab() {
  const [open, setOpen] = useState(null)
  const [outputs, setOutputs] = useState({})
  const [running, setRunning] = useState(null)
  const [errors, setErrors] = useState({})

  const run = async (s) => {
    setOpen(s.id)
    setRunning(s.id)
    setErrors((e) => ({ ...e, [s.id]: null }))
    try {
      const out = await s.run((progress) => setOutputs((o) => ({ ...o, [s.id]: progress })))
      setOutputs((o) => ({ ...o, [s.id]: out }))
    } catch (e) {
      setErrors((er) => ({ ...er, [s.id]: e.message }))
    } finally {
      setRunning(null)
    }
  }

  return (
    <div className="lab">
      <p className="lead">
        Each scenario breaks something on purpose with real requests against fresh accounts, then shows what the server
        did about it. Nothing here is simulated in the browser: the traces come from the backend.
      </p>
      <div className="lab-grid">
        {SCENARIOS.map((s) => (
          <div key={s.id} className={`scenario ${open === s.id ? 'open' : ''}`}>
            <div className="scenario-head">
              <Badge tone="info">{s.tag}</Badge>
              <h3>{s.title}</h3>
              <p>{s.problem}</p>
              <button disabled={running !== null} onClick={() => run(s)}>
                {running === s.id ? 'Running...' : outputs[s.id] ? 'Run again' : 'Run scenario'}
              </button>
              {s.long && <span className="muted small"> takes about 20 seconds</span>}
            </div>
            {(outputs[s.id] || errors[s.id] || running === s.id) && (
              <div className="scenario-body">
                {errors[s.id] && <Notice tone="bad">{errors[s.id]}</Notice>}
                {outputs[s.id] && <s.View out={outputs[s.id]} />}
                {!outputs[s.id] && running === s.id && <p className="muted">Sending requests...</p>}
              </div>
            )}
          </div>
        ))}
      </div>
    </div>
  )
}

function Verdict({ ok, children }) {
  return <Notice tone={ok ? 'good' : 'warn'}><strong>{ok ? 'Protected. ' : 'Result: '}</strong>{children}</Notice>
}

function SideBySide({ responses, labels }) {
  return (
    <div className="side-by-side">
      {responses.map((r, i) => (
        <div key={i} className="column">
          <ResponseLine res={r} label={labels[i]} />
          {!r.ok && <div className="small muted">{r.result?.detail}</div>}
          <TraceTimeline trace={r.trace} />
        </div>
      ))}
    </div>
  )
}

function RiskTable({ attempts, amounts, verdict, notes }) {
  const [shown, setShown] = useState(null)
  const firstDecline = attempts.findIndex((r) => !r.ok)
  return (
    <>
      <Verdict ok={firstDecline !== -1}>{verdict}</Verdict>
      <table className="plain">
        <thead><tr><th>#</th><th className="right">Amount</th><th>HTTP</th><th>Decision</th><th>Score</th><th>Why</th><th /></tr></thead>
        <tbody>
          {attempts.map((r, i) => {
            const risk = r.result?.risk
            const decision = risk?.decision ?? (r.ok ? 'APPROVE' : 'ERROR')
            return (
              <tr key={i}>
                <td>{i + 1}</td>
                <td className="right"><Amount value={amounts[i]} /></td>
                <td>{r.status}</td>
                <td><Badge tone={decision === 'APPROVE' ? 'good' : decision === 'REVIEW' ? 'warn' : 'bad'}>{decision}</Badge></td>
                <td>{risk?.score ?? '-'}</td>
                <td className="small">{risk?.reasons?.join('; ') || <span className="muted">no rule fired</span>}</td>
                <td><button className="link small" onClick={() => setShown(shown === i ? null : i)}>{shown === i ? 'hide' : 'trace'}</button></td>
              </tr>
            )
          })}
        </tbody>
      </table>
      {shown !== null && <TraceTimeline trace={attempts[shown].trace} />}
      <Takeaways items={notes} />
    </>
  )
}

function DeliveryView({ out }) {
  const received = out.received ?? []
  return (
    <>
      {out.done
        ? <Verdict ok={out.deliveries.every((d) => d.status === 'DELIVERED')}>Every event was eventually delivered, after the merchant's server failed twice.</Verdict>
        : <Notice tone="info">Watching the outbox live...</Notice>}
      <table className="plain">
        <thead><tr><th>Event</th><th>Status</th><th>Attempts</th><th>Last reply</th><th>Next attempt</th></tr></thead>
        <tbody>
          {out.deliveries.map((d) => (
            <tr key={d.id}>
              <td><code>{d.eventType}</code></td>
              <td><Badge tone={d.status === 'DELIVERED' ? 'good' : d.status === 'FAILED' ? 'bad' : 'info'}>{d.status}</Badge></td>
              <td>{d.attempts}</td>
              <td>{d.lastResponseStatus ? `HTTP ${d.lastResponseStatus}` : '-'}</td>
              <td className="small muted">{d.status === 'PENDING' && d.attempts > 0 ? formatTime(d.nextAttemptAt) : '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <h3>What the merchant's server saw</h3>
      <table className="plain">
        <thead><tr><th>Time</th><th>Event</th><th>Signature</th><th>Replied</th></tr></thead>
        <tbody>
          {received.filter((r) => out.deliveries.some((d) => d.id === r.deliveryId)).reverse().map((r, i) => (
            <tr key={i}>
              <td className="small muted">{formatTime(r.receivedAt)}</td>
              <td><code>{r.eventType}</code></td>
              <td>{r.signatureValid ? <Badge tone="good">valid</Badge> : <Badge tone="bad">invalid</Badge>}</td>
              <td><Badge tone={r.respondedWith === 200 ? 'good' : 'bad'}>HTTP {r.respondedWith}</Badge></td>
            </tr>
          ))}
        </tbody>
      </table>
      <Takeaways items={[
        'Each failure schedules the next attempt with exponential backoff (about 5 s, then 10 s, then 20 s ...) plus random jitter, so a recovering server is not flooded.',
        'The events were written to the outbox in the same transaction as the payment, so they survive even if our app crashes before sending.',
        'After 8 failed attempts a delivery is marked FAILED (dead letter) and can be retried manually.',
      ]} />
    </>
  )
}
