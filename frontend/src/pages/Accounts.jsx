import { useState } from 'react'
import { api, newKey } from '../api.js'
import { Amount, Badge, Card, Notice, useAction, useData } from '../components.jsx'
import { formatMoney, formatTime, parseMoney } from '../money.js'

export default function Accounts({ accounts, reloadAll }) {
  const [selected, setSelected] = useState('')
  const users = accounts.filter((a) => a.type === 'USER')
  const systems = accounts.filter((a) => a.type === 'SYSTEM')
  const account = accounts.find((a) => a.id === selected)

  return (
    <>
      <div className="grid-2">
        <CreateAccount onCreated={(a) => { reloadAll(); setSelected(a.id) }} />
        <Card title="System accounts" subtitle="Owned by the platform. These may go negative: EXTERNAL_BANK is negative by exactly the money users have deposited.">
          <table>
            <tbody>
              {systems.map((a) => (
                <tr key={a.id}>
                  <td><code>{a.systemCode}</code></td>
                  <td>{a.currency}</td>
                  <td className="right"><Amount value={a.balance} currency={a.currency} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      </div>

      <Card title="Customer and merchant accounts" subtitle="Balances are cached and kept in sync with the ledger entries in the same transaction.">
        <table>
          <thead><tr><th>Name</th><th>Currency</th><th className="right">Balance</th><th>Created</th><th /></tr></thead>
          <tbody>
            {users.map((a) => (
              <tr key={a.id} className={a.id === selected ? 'selected' : ''}>
                <td>{a.name}<div className="muted small mono">{a.id}</div></td>
                <td>{a.currency}</td>
                <td className="right"><Amount value={a.balance} currency={a.currency} /></td>
                <td className="muted nowrap">{formatTime(a.createdAt)}</td>
                <td className="right"><button className="secondary" onClick={() => setSelected(a.id)}>Open</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>

      {account && <AccountDetail key={account.id} account={account} onChange={reloadAll} />}
    </>
  )
}

function CreateAccount({ onCreated }) {
  const [name, setName] = useState('')
  const [currency, setCurrency] = useState('INR')
  const action = useAction()

  const submit = async (e) => {
    e.preventDefault()
    const created = await action.run(async () => (await api.post('/api/accounts', { name, currency })).data,
      (a) => `Created ${a.name}`)
    if (created) {
      setName('')
      onCreated(created)
    }
  }

  return (
    <Card title="Open an account">
      <form className="form" onSubmit={submit}>
        <label>Name<input value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Riya Mehta" required /></label>
        <label>Currency
          <select value={currency} onChange={(e) => setCurrency(e.target.value)}>
            <option>INR</option><option>USD</option>
          </select>
        </label>
        <button disabled={action.busy}>Create account</button>
      </form>
      <Notice result={action.result} />
    </Card>
  )
}

function AccountDetail({ account, onChange }) {
  const statement = useData(() => api.get(`/api/accounts/${account.id}/entries?size=25`))
  const [amount, setAmount] = useState('1000')
  const action = useAction()

  const move = (kind) => {
    const minor = parseMoney(amount)
    if (!minor) return
    const path = kind === 'deposit' ? '/api/wallet/deposits' : '/api/wallet/withdrawals'
    const body = kind === 'deposit'
      ? { accountId: account.id, amount: minor, bankReference: 'BANK-' + newKey().slice(0, 8).toUpperCase() }
      : { accountId: account.id, amount: minor }
    action.run(async () => {
      await api.post(path, body, { idempotencyKey: newKey() })
      onChange()
      statement.reload()
    }, `${kind === 'deposit' ? 'Deposited' : 'Withdrew'} ${formatMoney(minor, account.currency)}`)
  }

  return (
    <Card title={`Statement: ${account.name}`} subtitle={`Balance ${formatMoney(account.balance, account.currency)}`}>
      <div className="form inline">
        <label>Amount ({account.currency})<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
        <button disabled={action.busy || !parseMoney(amount)} onClick={() => move('deposit')}>Deposit from bank</button>
        <button disabled={action.busy || !parseMoney(amount)} className="secondary" onClick={() => move('withdrawal')}>Withdraw to bank</button>
      </div>
      <Notice result={action.result} />
      <table>
        <thead><tr><th>Type</th><th>Description</th><th className="right">Amount</th><th>Time</th></tr></thead>
        <tbody>
          {(statement.data?.content ?? []).map((line) => (
            <tr key={line.entryId}>
              <td><Badge value={line.type} /></td>
              <td>{line.description}</td>
              <td className="right"><Amount value={line.amount} currency={account.currency} signed /></td>
              <td className="muted nowrap">{formatTime(line.createdAt)}</td>
            </tr>
          ))}
          {statement.data?.content?.length === 0 && <tr><td colSpan="4" className="muted">No entries yet.</td></tr>}
        </tbody>
      </table>
    </Card>
  )
}
