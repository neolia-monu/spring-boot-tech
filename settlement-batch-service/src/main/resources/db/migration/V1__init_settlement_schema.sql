CREATE TABLE IF NOT EXISTS pending_settlement_transfers (
    id                      UUID            PRIMARY KEY,
    transfer_reference      VARCHAR(128)    NOT NULL UNIQUE,
    source_account_id       UUID            NOT NULL,
    destination_account_id  UUID            NOT NULL,
    amount                  NUMERIC(19, 4)  NOT NULL,
    currency                VARCHAR(3)      NOT NULL,
    settlement_date         DATE            NOT NULL,
    status                  VARCHAR(32)     NOT NULL DEFAULT 'COMPLETED',
    settled_at              TIMESTAMPTZ,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pending_settlement_date_status
    ON pending_settlement_transfers (settlement_date, status);

CREATE TABLE IF NOT EXISTS settlement_batches (
    id                UUID            PRIMARY KEY,
    settlement_date   DATE            NOT NULL,
    job_execution_id  BIGINT          NOT NULL,
    currency          VARCHAR(3)      NOT NULL,
    item_count        INT             NOT NULL DEFAULT 0,
    total_amount      NUMERIC(19, 4)  NOT NULL DEFAULT 0,
    skipped_count     INT             NOT NULL DEFAULT 0,
    status            VARCHAR(32)     NOT NULL,
    created_at        TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    UNIQUE (settlement_date, job_execution_id)
);

CREATE TABLE IF NOT EXISTS settlement_items (
    id                  UUID            PRIMARY KEY,
    batch_id            UUID            NOT NULL REFERENCES settlement_batches (id),
    transfer_id         UUID            NOT NULL UNIQUE REFERENCES pending_settlement_transfers (id),
    transfer_reference  VARCHAR(128)    NOT NULL,
    amount              NUMERIC(19, 4)  NOT NULL,
    currency            VARCHAR(3)      NOT NULL,
    settled_at          TIMESTAMPTZ     NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_settlement_items_batch_id
    ON settlement_items (batch_id);
