# LedgerPay

A payment processing backend built on a **double-entry ledger**, with a React front end that shows, step by step,
what the server does to process each request.

Every money movement is recorded as debit and credit entries that sum to exactly zero. On top of the ledger
sit wallet transfers with row-level locking, idempotent APIs, a card-style payment lifecycle
(authorize → capture → refund), signed webhooks delivered through a transactional outbox, rule-based fraud
checks, and a reconciliation job that proves the books still balance.

**Live demo:** https://ledgerpay-b3af.onrender.com · **API docs:** https://ledgerpay-b3af.onrender.com/swagger-ui.html

The demo gives each visitor a private sandbox and has two parts:

- **How a payment works**: one payment taken through create → authorize → capture → webhooks → refund → reconciliation.
  Each step shows the server's own trace: idempotency check, risk decision, row locks taken, ledger entries with
  balances before and after, state transition, outbox event, and commit or rollback.
- **Failure lab**: nine scenarios that break things on purpose with real requests: double-clicked payments,
  racing withdrawals, card-testing attacks, oversized amounts, a merchant server that is down, double capture,
  rounding on partial refunds, an unbalanced journal entry, and a bank statement that disagrees with the ledger.

![Java](https://img.shields.io/badge/Java-17-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-6db33f)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Flyway-336791) ![React](https://img.shields.io/badge/React-19-61dafb)

## Highlights

| Problem | How LedgerPay solves it |
|---|---|
| Floating-point rounding errors | All amounts are `long` minor units (paise). Fees use integer math with half-up rounding. |
| Money appearing or vanishing | Double-entry: every transaction's entries must sum to 0. System accounts (`EXTERNAL_BANK`, `FEES_REVENUE`, `PAYMENT_HOLDS`) represent the outside world, so the whole ledger always sums to 0. |
| Two requests overdrawing one account | `SELECT ... FOR UPDATE` row locks, always taken in ascending account-id order to rule out deadlocks. |
| Client retries charging twice | `Idempotency-Key` header. The key is claimed, the work is done and the response is stored in **one** DB transaction; a unique constraint makes concurrent duplicates lose safely. |
| Double capture of a payment | Explicit state machine plus `@Version` optimistic locking. |
| Lost or forged webhooks | Transactional outbox, HMAC-SHA256 signatures with timestamp (replay protection), exponential backoff with jitter, dead-letter state, SSRF guard. |
| Fraud | Amount limit, velocity and anomaly rules → approve / review / decline with a score; every decision is audited. |
| Silent data corruption | Nightly reconciliation: ledger sums to zero, every transaction balanced, cached balances equal recomputed balances, holds equal authorized payments. Plus bank-statement matching. |
| "What did the server actually do?" | Opt-in request tracing: send `X-Trace: true` and the response comes back as `{result, trace}`, listing every processing step with timings, including COMMIT or ROLLBACK. Zero cost when off. |

## Architecture

```mermaid
flowchart LR
    UI[React walkthrough + failure lab] -->|REST + Idempotency-Key + X-Trace| API[Spring Boot controllers]
    API --> W[Wallet service]
    API --> P[Payment service<br/>state machine]
    W --> F[Fraud rules]
    P --> F
    W --> L[Ledger service<br/>double-entry + row locks]
    P --> L
    P --> O[(Webhook outbox)]
    L --> DB[(PostgreSQL)]
    O --> DB
    D[Dispatcher<br/>retry + backoff] -->|HMAC-signed POST| M[Merchant endpoint]
    D --> O
    R[Reconciliation job] --> DB
```

### Payment money flow

| Step | Debit | Credit |
|---|---|---|
| Authorize ₹500 | customer −500 | `PAYMENT_HOLDS` +500 |
| Capture | `PAYMENT_HOLDS` −500 | merchant +490, `FEES_REVENUE` +10 |
| Cancel (before capture) | `PAYMENT_HOLDS` −500 | customer +500 |
| Refund ₹250 | merchant −245, `FEES_REVENUE` −5 | customer +250 |

## Performance

Measured with [`scripts/loadtest.mjs`](scripts/loadtest.mjs): 50 concurrent clients sending transfers between
20 accounts for 30 seconds, on a laptop against the in-memory H2 database.

| Metric | Result |
|---|---|
| Transfers completed | 26,593 (0 errors) |
| Throughput | ~885 transfers/s |
| Latency p50 / p95 / p99 | 48 ms / 139 ms / 233 ms |
| Ledger total after run | 0 |
| Money conserved across accounts | yes |
| 200 replayed requests with old keys | all replayed, no balance change |
| Reconciliation after run | PASSED |

## Running locally

Requirements: Java 17, Maven, Node 18+.

```bash
# backend + built frontend on http://localhost:8080
cd frontend && npm install && npm run build && cd ..
mvn spring-boot:run
```

For frontend development with hot reload, run `mvn spring-boot:run` and, in another terminal,
`cd frontend && npm run dev` (http://localhost:5173, API calls are proxied to 8080).

Locally the app uses an in-memory H2 database in PostgreSQL mode.

```bash
mvn test                                  # 76 tests: unit, integration, concurrency, HTTP, tracing
node scripts/loadtest.mjs http://localhost:8080 50 30 20
```

## API overview

| Method | Path | Notes |
|---|---|---|
| `POST` | `/api/accounts` | open an account |
| `GET` | `/api/accounts/{id}/entries` | paginated statement |
| `POST` | `/api/wallet/deposits` · `/withdrawals` · `/transfers` | require `Idempotency-Key` |
| `POST` | `/api/payments` | create (requires `Idempotency-Key`) |
| `POST` | `/api/payments/{id}/authorize` · `/capture` · `/cancel` | state transitions |
| `POST` | `/api/payments/{id}/refunds` | partial or full (requires `Idempotency-Key`) |
| `POST` | `/api/webhooks/endpoints` | register an endpoint, returns signing secret once |
| `GET` | `/api/webhooks/deliveries` | outbox status, attempts, errors |
| `POST` | `/api/reconciliation/runs` | ledger self-check |
| `POST` | `/api/reconciliation/bank-statement` | CSV `reference,type,amount` |
| `GET` | `/api/ledger/total` | must always be 0 |
| `POST` | `/api/sandbox` · `/api/sandbox/accounts` | private demo accounts, funded through normal deposits |

Any request can send `X-Trace: true` to get the processing trace alongside the result.

Errors use RFC 7807 problem details: `400` malformed, `404` not found, `409` conflict / invalid state,
`422` business rule (insufficient funds, risk decline, unbalanced entries).

## Deployment

Docker multi-stage build (Node → Maven → JRE) deployed on Render, with PostgreSQL on Neon.
Configuration lives in [`render.yaml`](render.yaml); database credentials are set as environment variables in
the Render dashboard and never committed. Schema changes are versioned Flyway migrations.

## Project structure

```
src/main/java/com/ledgerpay/
  account/         accounts, system accounts
  ledger/          journal transactions, entries, posting rules, locking
  wallet/          deposits, withdrawals, transfers
  payment/         payment state machine, fees, refunds
  idempotency/     Idempotency-Key handling
  fraud/           risk rules and audit log
  webhook/         outbox, dispatcher, HMAC signing, SSRF guard
  reconciliation/  ledger self-checks, bank statement matching
  trace/           opt-in per-request processing trace (filter, ThreadLocal, response wrapper)
  sandbox/         private per-visitor demo accounts
  demo/            demo webhook receiver that verifies signatures
frontend/          React + Vite: guided walkthrough and failure lab
```

## Known limitations and next steps

- No authentication: a real deployment would use OAuth2/JWT for users and API keys per merchant.
- The webhook dispatcher assumes one instance; multiple instances would claim rows with `FOR UPDATE SKIP LOCKED`.
- Hot system accounts (`EXTERNAL_BANK`) serialize writes; at scale they would be sharded into sub-accounts.
- Multi-currency transfers (FX) are not supported; each transaction is single-currency by design.
