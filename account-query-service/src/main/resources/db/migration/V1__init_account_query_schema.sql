CREATE TABLE account_projections (
    account_id      UUID PRIMARY KEY,
    account_number  VARCHAR(64)    NOT NULL,
    owner_name      VARCHAR(255)   NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    balance         NUMERIC(19, 4) NOT NULL,
    status          VARCHAR(32)    NOT NULL DEFAULT 'ACTIVE',
    ledger_version  BIGINT         NOT NULL DEFAULT 0,
    last_event_id   UUID,
    last_event_at   TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ    NOT NULL
);

CREATE TABLE transfer_history_projections (
    id                      UUID PRIMARY KEY,
    transfer_id             UUID           NOT NULL,
    account_id              UUID           NOT NULL,
    counterparty_account_id UUID           NOT NULL,
    direction               VARCHAR(16)    NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount                  NUMERIC(19, 4) NOT NULL,
    currency                VARCHAR(3)     NOT NULL,
    balance_after           NUMERIC(19, 4) NOT NULL,
    description             VARCHAR(500),
    correlation_id          VARCHAR(128),
    occurred_at             TIMESTAMPTZ    NOT NULL
);

CREATE INDEX idx_transfer_history_account_occurred
    ON transfer_history_projections (account_id, occurred_at DESC);
CREATE INDEX idx_transfer_history_transfer_id
    ON transfer_history_projections (transfer_id);

CREATE TABLE processed_events (
    event_id        UUID PRIMARY KEY,
    event_type      VARCHAR(64)  NOT NULL,
    topic           VARCHAR(128) NOT NULL,
    correlation_id  VARCHAR(128),
    processed_at    TIMESTAMPTZ  NOT NULL
);
