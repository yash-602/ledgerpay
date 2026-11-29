import { useState } from 'react'
import { api, newKey } from '../api.js'
import { AccountSelect, Amount, Badge, Card, EntryList, Notice, useAction, useData } from '../components.jsx'
import { formatMoney, formatTime, parseMoney, shortId } from '../money.js'

const FLOW = ['CREATED', 'AUTHORIZED', 'CAPTURED', 'REFUNDED']

export default function Payments({ accounts, accountsById, reloadAll }) {
  const payments = useData(() => api.get('/api/payments?limit=30'), { interval: 5000 })
  const [merchant, setMerchant] = useState('')
  const [customer, setCustomer] = useState('')
  const [amount, setAmount] = useState('499')
  const [description, setDescription] = useState('Wireless earbuds')
  const [openId, setOpenId] = useState(null)
  const action = useAction()

  const refresh = () => {
    payments.reload()
    reloadAll()
  }

  const create = () => action.run(async () => {
    const res = await api.post('/api/payments',
      { merchantAccountId: merchant, amount: parseMoney(amount), description }, { idempotencyKey: newKey() })
    setOpenId(res.data.id)
    refresh()
  }, 'Payment created. Next: authorize it with a customer account.')

  const transition = (id, verb, body) => action.run(async () => {
    const res = verb === 'refunds'
      ? await api.post(`/api/payments/${id}/refunds`, body, { idempotencyKey: newKey() })
      : await api.post(`/api/payments/${id}/${verb}`, body)
    setOpenId(id)
    refresh()
    return res.data
  }, (p) => `Payment ${shortId(p.id)} is now ${p.status}${p.failureReason ? ': ' + p.failureReason : ''}`)

  return (
    <>
      <div className="grid-2">
        <Card title="Create a payment" subtitle="A merchant asks to be paid. No money moves yet.">
          <div className="form">
            <label>Merchant<AccountSelect accounts={accounts} value={merchant} onChange={setMerchant} /></label>
            <label>Amount<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
            <label>Description<input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={255} /></label>
            <button disabled={action.busy || !merchant || !parseMoney(amount) || !description} onClick={create}>Create payment</button>
          </div>
        </Card>
        <Card title="How a card-style payment works">
          <ol className="flow">
            <li><Badge value="AUTHORIZED" /> customer → <code>PAYMENT_HOLDS</code>: funds reserved, merchant not paid yet</li>
            <li><Badge value="CAPTURED" /> <code>PAYMENT_HOLDS</code> → merchant (98%) + <code>FEES_REVENUE</code> (2%)</li>
            <li><Badge value="CANCELLED" /> before capture: the hold goes back to the customer</li>
            <li><Badge value="REFUNDED" /> merchant + fee → customer, partial refunds allowed</li>
          </ol>
          <label className="form">Customer used for "Authorize"
            <AccountSelect accounts={accounts} value={customer} onChange={setCustomer}
                           filter={(a) => a.type === 'USER' && a.id !== merchant} />
          </label>
        </Card>
      </div>

      <Notice result={action.result} />

      <Card title="Payments" subtitle="Only the actions the state machine allows are offered.">
        <table>
          <thead><tr><th>Payment</th><th>Merchant</th><th className="right">Amount</th><th>Status</th><th>Actions</th></tr></thead>
          <tbody>
            {(payments.data ?? []).map((p) => (
              <PaymentRow key={p.id} p={p} accountsById={accountsById} busy={action.busy} customer={customer}
                          open={openId === p.id} onToggle={() => setOpenId(openId === p.id ? null : p.id)}
                          onAction={transition} />
            ))}
          </tbody>
        </table>
      </Card>
    </>
  )
}

function PaymentRow({ p, accountsById, busy, customer, open, onToggle, onAction }) {
  const [refund, setRefund] = useState('')
  const refundMinor = parseMoney(refund)

  return (
    <>
      <tr className={open ? 'selected' : ''}>
        <td>
          <button className="link" onClick={onToggle}>{p.description}</button>
          <div className="muted small mono">{shortId(p.id)} · {formatTime(p.createdAt)}</div>
        </td>
        <td>{accountsById[p.merchantAccountId]?.name ?? shortId(p.merchantAccountId)}</td>
        <td className="right">
          <Amount value={p.amount} currency={p.currency} />
          {p.refundedAmount > 0 && <div className="muted small">refunded {formatMoney(p.refundedAmount, p.currency)}</div>}
        </td>
        <td><Badge value={p.status} />{p.failureReason && <div className="muted small">{p.failureReason}</div>}</td>
        <td className="actions">
          {p.status === 'CREATED' && (
            <button disabled={busy || !customer} title={customer ? '' : 'Pick a customer above'}
                    onClick={() => onAction(p.id, 'authorize', { customerAccountId: customer })}>Authorize</button>
          )}
          {p.status === 'AUTHORIZED' && <button disabled={busy} onClick={() => onAction(p.id, 'capture')}>Capture</button>}
          {(p.status === 'CREATED' || p.status === 'AUTHORIZED') && (
            <button className="secondary" disabled={busy} onClick={() => onAction(p.id, 'cancel')}>Cancel</button>
          )}
          {p.refundableAmount > 0 && (
            <span className="refund">
              <input placeholder={formatMoney(p.refundableAmount, p.currency)} value={refund}
                     onChange={(e) => setRefund(e.target.value)} inputMode="decimal" />
              <button className="secondary" disabled={busy || !refundMinor}
                      onClick={() => { onAction(p.id, 'refunds', { amount: refundMinor }); setRefund('') }}>Refund</button>
            </span>
          )}
        </td>
      </tr>
      {open && (
        <tr className="detail-row">
          <td colSpan="5"><PaymentDetail id={p.id} status={p.status} accountsById={accountsById} /></td>
        </tr>
      )}
    </>
  )
}

function PaymentDetail({ id, status, accountsById }) {
  const detail = useData(() => api.get(`/api/payments/${id}`), { interval: 4000 })
  const d = detail.data
  if (!d) return <p className="muted">Loading…</p>
  const reached = FLOW.indexOf(status === 'PARTIALLY_REFUNDED' ? 'CAPTURED' : status)

  return (
    <div className="payment-detail">
      <div className="timeline">
        {FLOW.map((s, i) => (
          <span key={s} className={i <= reached ? 'step done' : 'step'}>{s}</span>
        ))}
        {['CANCELLED', 'FAILED'].includes(status) && <span className="step stop">{status}</span>}
      </div>
      <p className="muted small">
        Fee {formatMoney(d.payment.feeAmount, d.payment.currency)} · customer{' '}
        {accountsById[d.payment.customerAccountId]?.name ?? '-'} · {d.ledgerTransactions.length} ledger transactions
      </p>
      <div className="txn-grid">
        {d.ledgerTransactions.map((t) => (
          <div key={t.id} className="txn">
            <Badge value={t.type} />
            <EntryList entries={t.entries} accountsById={accountsById} currency={d.payment.currency} />
          </div>
        ))}
      </div>
    </div>
  )
}
