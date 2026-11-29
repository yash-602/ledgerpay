// Load test for LedgerPay transfers. Node 18+ (uses built-in fetch), no dependencies.
//
//   node scripts/loadtest.mjs [baseUrl] [concurrency] [seconds] [accounts]
//   node scripts/loadtest.mjs http://localhost:8080 50 30 20
//
// Start the app with the velocity rule relaxed first, otherwise the risk engine
// (correctly) declines most of this synthetic traffic:
//   java -jar target/ledgerpay.jar --ledgerpay.fraud.velocity-max-count=1000000
//
// Afterwards it verifies correctness, not just speed: the ledger must sum to zero,
// money must be conserved across the test accounts, the reconciliation job must
// pass, and replaying requests with old idempotency keys must not move money.

import { randomUUID } from 'node:crypto'
import { writeFileSync } from 'node:fs'

const BASE = process.argv[2] ?? 'http://localhost:8080'
const CONCURRENCY = Number(process.argv[3] ?? 50)
const SECONDS = Number(process.argv[4] ?? 30)
const ACCOUNTS = Number(process.argv[5] ?? 20)
const START_BALANCE = 10_000_000 // INR 1,00,000 in paise

async function call(method, path, body, key) {
  const headers = { 'Content-Type': 'application/json' }
  if (key) headers['Idempotency-Key'] = key
  const res = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined })
  const text = await res.text()
  return { status: res.status, replayed: res.headers.get('idempotent-replayed') === 'true', json: text ? JSON.parse(text) : null }
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0
  const i = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1)
  return sorted[Math.max(0, i)]
}

async function main() {
  console.log(`Target ${BASE} | ${CONCURRENCY} concurrent clients | ${SECONDS}s | ${ACCOUNTS} accounts`)

  const ids = []
  for (let i = 0; i < ACCOUNTS; i++) {
    const acc = await call('POST', '/api/accounts', { name: `Load ${i}`, currency: 'INR' })
    await call('POST', '/api/wallet/deposits',
      { accountId: acc.json.id, amount: START_BALANCE, bankReference: `LOAD-${randomUUID()}` }, randomUUID())
    ids.push(acc.json.id)
  }
  const expectedTotal = START_BALANCE * ACCOUNTS

  const latencies = []
  const statuses = {}
  const sent = [] // remembered for the idempotency replay check
  const deadline = Date.now() + SECONDS * 1000

  async function worker() {
    while (Date.now() < deadline) {
      const from = ids[Math.floor(Math.random() * ids.length)]
      let to = ids[Math.floor(Math.random() * ids.length)]
      if (to === from) to = ids[(ids.indexOf(from) + 1) % ids.length]
      const body = { fromAccountId: from, toAccountId: to, amount: 100 + Math.floor(Math.random() * 50_000) }
      const key = randomUUID()
      const t0 = performance.now()
      try {
        const res = await call('POST', '/api/wallet/transfers', body, key)
        latencies.push(performance.now() - t0)
        statuses[res.status] = (statuses[res.status] ?? 0) + 1
        if (res.status === 201 && sent.length < 500) sent.push({ body, key })
      } catch (e) {
        statuses.network = (statuses.network ?? 0) + 1
      }
    }
  }

  const started = performance.now()
  await Promise.all(Array.from({ length: CONCURRENCY }, worker))
  const elapsed = (performance.now() - started) / 1000

  latencies.sort((a, b) => a - b)
  const ok = statuses[201] ?? 0
  const result = {
    requests: latencies.length,
    successfulTransfers: ok,
    statusCounts: statuses,
    seconds: Number(elapsed.toFixed(1)),
    throughputPerSecond: Number((latencies.length / elapsed).toFixed(1)),
    latencyMs: {
      p50: Number(percentile(latencies, 50).toFixed(1)),
      p95: Number(percentile(latencies, 95).toFixed(1)),
      p99: Number(percentile(latencies, 99).toFixed(1)),
      max: Number((latencies.at(-1) ?? 0).toFixed(1)),
    },
  }

  // Correctness checks
  const before = (await call('GET', '/api/ledger/total')).json
  let total = 0
  for (const id of ids) total += (await call('GET', `/api/accounts/${id}/balance`)).json.balance

  const replays = await Promise.all(sent.slice(0, 200).map((s) => call('POST', '/api/wallet/transfers', s.body, s.key)))
  let totalAfterReplay = 0
  for (const id of ids) totalAfterReplay += (await call('GET', `/api/accounts/${id}/balance`)).json.balance
  const recon = (await call('POST', '/api/reconciliation/runs')).json

  result.correctness = {
    ledgerTotal: before.total,
    moneyConserved: total === expectedTotal,
    replaysAllReplayed: replays.every((r) => r.status === 201 && r.replayed),
    replayCount: replays.length,
    balancesUnchangedByReplay: totalAfterReplay === total,
    reconciliation: recon.status,
  }

  console.log(JSON.stringify(result, null, 2))
  writeFileSync('loadtest-results.json', JSON.stringify(result, null, 2))
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
