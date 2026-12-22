CREATE TABLE fraud_alerts (
    id                      UUID            PRIMARY KEY,
    event_id                UUID,
    transfer_id             UUID,
    source_account_id       UUID,
    destination_account_id  UUID,
    amount                  NUMERIC(19, 4)  NOT NULL,
    currency                VARCHAR(10)     NOT NULL,
    description             VARCHAR(500),
    deterministic_score     INTEGER         NOT NULL,
    ai_score                INTEGER,
    final_score             INTEGER         NOT NULL,
    risk_level              VARCHAR(20)     NOT NULL,
    triggered_rules         VARCHAR(500),
    ai_summary              VARCHAR(1000),
    model_used              VARCHAR(100)    NOT NULL,
    ai_degraded             BOOLEAN         NOT NULL DEFAULT FALSE,
    correlation_id          VARCHAR(128),
    trace_parent            VARCHAR(256),
    occurred_at             TIMESTAMPTZ     NOT NULL,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fraud_alerts_created_at ON fraud_alerts (created_at DESC);
CREATE INDEX idx_fraud_alerts_transfer_id ON fraud_alerts (transfer_id);

CREATE TABLE processed_fraud_events (
    event_id                UUID            PRIMARY KEY,
    event_type              VARCHAR(64)     NOT NULL,
    topic                   VARCHAR(128)    NOT NULL,
    source_account_id       UUID,
    destination_account_id  UUID,
    risk_score              INTEGER,
    correlation_id          VARCHAR(128),
    processed_at            TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_processed_fraud_source_time ON processed_fraud_events (source_account_id, processed_at DESC);
CREATE INDEX idx_processed_fraud_pair_time ON processed_fraud_events (source_account_id, destination_account_id, processed_at DESC);
