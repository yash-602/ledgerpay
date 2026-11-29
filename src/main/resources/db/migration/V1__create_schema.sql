-- All money columns are BIGINT minor units (paise for INR, cents for USD).

CREATE TABLE accounts (
    id          UUID         PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    type        VARCHAR(16)  NOT NULL,
    system_code VARCHAR(32),
    currency    VARCHAR(3)   NOT NULL,
    balance     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_accounts_system_code UNIQUE (system_code, currency)
);

CREATE TABLE journal_transactions (
    id                 UUID         PRIMARY KEY,
    type               VARCHAR(32)  NOT NULL,
    description        VARCHAR(255) NOT NULL,
    external_reference VARCHAR(100),
    payment_id         UUID,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_journal_transactions_external_reference UNIQUE (external_reference)
);
CREATE INDEX idx_journal_transactions_payment ON journal_transactions (payment_id);
CREATE INDEX idx_journal_transactions_created ON journal_transactions (created_at);

CREATE TABLE ledger_entries (
    id             UUID   PRIMARY KEY,
    transaction_id UUID   NOT NULL REFERENCES journal_transactions (id),
    account_id     UUID   NOT NULL REFERENCES accounts (id),
    amount         BIGINT NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_ledger_entries_amount_non_zero CHECK (amount <> 0)
);
CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (account_id, created_at);
CREATE INDEX idx_ledger_entries_transaction ON ledger_entries (transaction_id);

CREATE TABLE idempotency_records (
    id              UUID         PRIMARY KEY,
    scope           VARCHAR(100) NOT NULL,
    idem_key        VARCHAR(255) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INTEGER,
    response_body   VARCHAR(20000),
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_idempotency_scope_key UNIQUE (scope, idem_key)
);
CREATE INDEX idx_idempotency_created ON idempotency_records (created_at);

CREATE TABLE fraud_checks (
    id         UUID          PRIMARY KEY,
    account_id UUID          NOT NULL REFERENCES accounts (id),
    operation  VARCHAR(32)   NOT NULL,
    amount     BIGINT        NOT NULL,
    decision   VARCHAR(16)   NOT NULL,
    score      INTEGER       NOT NULL,
    reasons    VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_fraud_checks_account_created ON fraud_checks (account_id, created_at);

CREATE TABLE payments (
    id                  UUID         PRIMARY KEY,
    merchant_account_id UUID         NOT NULL REFERENCES accounts (id),
    customer_account_id UUID         REFERENCES accounts (id),
    amount              BIGINT       NOT NULL,
    currency            VARCHAR(3)   NOT NULL,
    status              VARCHAR(32)  NOT NULL,
    fee_amount          BIGINT       NOT NULL DEFAULT 0,
    refunded_amount     BIGINT       NOT NULL DEFAULT 0,
    fee_refunded        BIGINT       NOT NULL DEFAULT 0,
    description         VARCHAR(255) NOT NULL,
    failure_reason      VARCHAR(500),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    version             BIGINT       NOT NULL,
    CONSTRAINT ck_payments_amount_positive CHECK (amount > 0)
);
CREATE INDEX idx_payments_status ON payments (status);
CREATE INDEX idx_payments_created ON payments (created_at);

CREATE TABLE webhook_endpoints (
    id         UUID         PRIMARY KEY,
    account_id UUID         NOT NULL REFERENCES accounts (id),
    url        VARCHAR(500) NOT NULL,
    secret     VARCHAR(100) NOT NULL,
    active     BOOLEAN      NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_webhook_endpoints_account ON webhook_endpoints (account_id);

CREATE TABLE webhook_deliveries (
    id                   UUID           PRIMARY KEY,
    endpoint_id          UUID           NOT NULL REFERENCES webhook_endpoints (id),
    event_id             UUID           NOT NULL,
    event_type           VARCHAR(64)    NOT NULL,
    payload              VARCHAR(20000) NOT NULL,
    status               VARCHAR(16)    NOT NULL,
    attempts             INTEGER        NOT NULL,
    next_attempt_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    last_attempt_at      TIMESTAMP WITH TIME ZONE,
    last_response_status INTEGER,
    last_error           VARCHAR(500),
    delivered_at         TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_webhook_deliveries_due ON webhook_deliveries (status, next_attempt_at);

CREATE TABLE reconciliation_runs (
    id          UUID           PRIMARY KEY,
    type        VARCHAR(32)    NOT NULL,
    status      VARCHAR(16)    NOT NULL,
    summary     VARCHAR(500)   NOT NULL,
    details     VARCHAR(20000) NOT NULL,
    started_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_reconciliation_runs_started ON reconciliation_runs (started_at);
