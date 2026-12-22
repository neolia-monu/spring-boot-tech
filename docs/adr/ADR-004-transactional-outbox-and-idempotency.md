# ADR-004: Transactional Outbox & Idempotency Key Contracts

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
Dual writes to PostgreSQL and Kafka are unsafe: a crash between commit and publish loses events, and network retries from clients can cause duplicate financial transfers.

## Decision
Define shared contracts in `common-lib`:
- **`OutboxEvent`**: Persisted atomically in the same database transaction as ledger mutations, then relayed to Kafka (`ledger.events.v1`) with at-least-once delivery semantics.
- **`IdempotencyRecord`**: Keyed by the client-supplied `X-Idempotency-Key` header (constants in `CorrelationHeaders`) so retried requests replay the original outcome safely without double-charging.
- Consumers process events idempotently and route unrecoverable failures to a Dead Letter Queue (`ledger.events.v1.dlq`).

## Consequences
- Positive: Eliminates dual-write anomalies and protects against client retry storms.
- Negative: Requires periodic outbox polling in default `polling` mode. Low-latency dual-mode Debezium WAL CDC rollout and trade-offs are documented in [ADR-007: Dual-Mode Outbox Relay — Polling vs Debezium WAL CDC](ADR-007-debezium-cdc-outbox-relay.md).
