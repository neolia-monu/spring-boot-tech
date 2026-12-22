CREATE TABLE accounts (
    id              UUID PRIMARY KEY,
    account_number  VARCHAR(64)    NOT NULL UNIQUE,
    owner_name      VARCHAR(255)   NOT NULL,
    currency        VARCHAR(3)     NOT NULL DEFAULT 'USD',
    balance         NUMERIC(19, 4) NOT NULL CHECK (balance >= 0),
    status          VARCHAR(32)    NOT NULL DEFAULT 'ACTIVE',
    version         BIGINT         NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL
);

CREATE TABLE transfers (
    id                      UUID PRIMARY KEY,
    source_account_id       UUID           NOT NULL REFERENCES accounts (id),
    destination_account_id  UUID           NOT NULL REFERENCES accounts (id),
    amount                  NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency                VARCHAR(3)     NOT NULL,
    description             VARCHAR(500),
    status                  VARCHAR(32)    NOT NULL,
    idempotency_key         VARCHAR(128)   NOT NULL UNIQUE,
    correlation_id          VARCHAR(128),
    created_at              TIMESTAMPTZ    NOT NULL,
    CONSTRAINT chk_distinct_accounts CHECK (source_account_id <> destination_account_id)
);

CREATE TABLE ledger_entries (
    id              UUID PRIMARY KEY,
    transfer_id     UUID           NOT NULL REFERENCES transfers (id),
    account_id      UUID           NOT NULL REFERENCES accounts (id),
    entry_type      VARCHAR(16)    NOT NULL CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    amount          NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency        VARCHAR(3)     NOT NULL,
    balance_after   NUMERIC(19, 4) NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL
);

CREATE INDEX idx_ledger_entries_transfer_id ON ledger_entries (transfer_id);
CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (account_id, created_at DESC);

CREATE TABLE idempotency_keys (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INT          NOT NULL,
    response_body   TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL
);

CREATE TABLE outbox_events (
    event_id        UUID PRIMARY KEY,
    aggregate_type  VARCHAR(64)  NOT NULL,
    aggregate_id    VARCHAR(128) NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    topic           VARCHAR(128) NOT NULL,
    payload         TEXT         NOT NULL,
    correlation_id  VARCHAR(128),
    trace_parent    VARCHAR(256),
    status          VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    occurred_at     TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ,
    retry_count     INT          NOT NULL DEFAULT 0,
    last_error      TEXT
);

CREATE INDEX idx_outbox_events_status_occurred ON outbox_events (status, occurred_at);
