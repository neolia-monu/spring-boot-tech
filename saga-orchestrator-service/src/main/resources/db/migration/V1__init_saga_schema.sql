CREATE TABLE cross_border_sagas (
    id                      UUID            PRIMARY KEY,
    idempotency_key         VARCHAR(128)    NOT NULL UNIQUE,
    source_account_id       UUID            NOT NULL,
    destination_account_id  UUID            NOT NULL,
    amount                  NUMERIC(19, 4)  NOT NULL,
    source_currency         VARCHAR(10)     NOT NULL,
    target_currency         VARCHAR(10)     NOT NULL,
    description             VARCHAR(500),
    fx_rate                 NUMERIC(19, 6),
    converted_amount        NUMERIC(19, 4),
    fx_quote_id             VARCHAR(128),
    ledger_debit_ref        VARCHAR(128),
    ledger_refund_ref       VARCHAR(128),
    external_rail_ref       VARCHAR(128),
    status                  VARCHAR(32)     NOT NULL,
    current_step            VARCHAR(64)     NOT NULL,
    failure_reason          VARCHAR(1000),
    correlation_id          VARCHAR(128),
    trace_parent            VARCHAR(256),
    version                 BIGINT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_cross_border_sagas_created_at ON cross_border_sagas (created_at DESC);

CREATE TABLE saga_step_logs (
    id                      UUID            PRIMARY KEY,
    saga_id                 UUID            NOT NULL REFERENCES cross_border_sagas(id),
    step_name               VARCHAR(64)     NOT NULL,
    step_type               VARCHAR(20)     NOT NULL,
    status                  VARCHAR(20)     NOT NULL,
    external_reference      VARCHAR(128),
    idempotency_key         VARCHAR(128),
    detail                  VARCHAR(1000),
    correlation_id          VARCHAR(128),
    trace_parent            VARCHAR(256),
    executed_at             TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_saga_step_logs_saga_time ON saga_step_logs (saga_id, executed_at ASC);

CREATE TABLE saga_idempotency_keys (
    idempotency_key         VARCHAR(128)    PRIMARY KEY,
    saga_id                 UUID            NOT NULL REFERENCES cross_border_sagas(id),
    request_fingerprint     VARCHAR(128)    NOT NULL,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);
