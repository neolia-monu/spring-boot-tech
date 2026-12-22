package io.nexuspay.ledger.outbox;

/**
 * Selects how {@code outbox_events} rows are relayed to Kafka.
 */
public enum OutboxRelayMode {
    /** Application-level scheduled poller ({@link OutboxRelayPublisher}). */
    POLLING,
    /** PostgreSQL logical WAL streaming via Debezium {@code PostgresConnector} and Outbox EventRouter SMT. */
    CDC
}
