# ADR-007: Dual-Mode Outbox Relay — Polling vs Debezium WAL CDC

- **Status**: Accepted
- **Date**: 2026-12-22
- **Supersedes / Extends**: [ADR-004: Transactional Outbox & Idempotency Key Contracts](ADR-004-transactional-outbox-and-idempotency.md)

## Context
In [ADR-004](ADR-004-transactional-outbox-and-idempotency.md), `ledger-service` writes domain events atomically into `outbox_events` in PostgreSQL alongside double-entry ledger mutations. The initial `v1.0.0` implementation relies on `OutboxRelayPublisher`, a scheduled application-level poller that queries `status = 'PENDING'` rows every second, sends them to Kafka, and updates `status = 'PUBLISHED'`.

While simple and self-contained, polling introduces trade-offs under higher write throughput and stricter latency targets:
- Steady read/write amplification on PostgreSQL even when traffic is idle.
- Delivery latency bounded by `nexuspay.ledger.outbox.poll-interval-ms`.
- Horizontal scaling coordination concerns (multiple `ledger-service` replicas polling the same table risk duplicate sends or lock contention without `SKIP LOCKED` / leader election).

## Decision
Introduce a **dual-mode outbox relay** controlled by `nexuspay.ledger.outbox.mode` (`OUTBOX_MODE`, default `polling`):

1. **`polling` mode (default)**: Keeps `OutboxRelayPublisher` enabled for zero-extra-infra local development and simple deployments.
2. **`cdc` mode**: Disables `OutboxRelayPublisher` via `@ConditionalOnProperty` while `LedgerService` continues writing `outbox_events` atomically. A Debezium PostgreSQL connector (`io.debezium.connector.postgresql.PostgresConnector` with `pgoutput`) streams WAL inserts from the Flyway-managed logical publication `nexuspay_outbox_pub` (`V2__enable_cdc_outbox_publication.sql`).
3. **Outbox EventRouter SMT**: `docker/debezium/ledger-outbox-connector.json` routes inserts by the `topic` column (`${routedByValue}`), sets the Kafka key to `aggregate_id`, emits raw JSON `payload` using `StringConverter` (`schemas.enable=false`), skips `u,d,t` operations, and promotes `event_id`, `event_type`, `correlation_id`, and `trace_parent` into Kafka headers (`X-Event-Id`, `X-Event-Type`, `X-Correlation-Id`, `traceparent`) to match `LedgerEventsKafkaListener` identically. Note: `transforms.outbox.table.field.event.timestamp` is intentionally omitted because `outbox_events.occurred_at` is PostgreSQL `TIMESTAMPTZ` (decoded by Debezium `pgoutput` as a `ZonedTimestamp` string), whereas Debezium 2.7.3 `EventRouter` strictly requires an `INT64` field; omitting it instructs EventRouter to use the WAL event timestamp (`ts_ms`) while `occurredAt` remains preserved inside the JSON payload.
4. **Observability**: `OutboxModeHealthIndicator` exposes `/actuator/health` details (`mode`, `topic`, `publicationName`, `pollingEnabled`).

## Trade-Off Comparison

| Dimension | Polling (`OutboxRelayPublisher`) | Debezium WAL CDC (`pgoutput`) |
| :--- | :--- | :--- |
| **End-to-end Latency** | Poll-interval bound (~1s default; higher under batching) | Sub-second (near real-time WAL streaming) |
| **PostgreSQL Load** | Periodic `SELECT` scans + `UPDATE status='PUBLISHED'` write amplification | Zero polling queries; reads sequential WAL stream already written for durability |
| **Ordering & Scaling** | Multi-replica polling requires locking/deduplication coordination | Single logical replication slot preserves commit order cleanly |
| **Replication Slot / WAL Bloat Risk** | None | **High if neglected**: a stalled/deleted Debezium connector retains WAL segments until disk exhaustion (`max_slot_wal_keep_size` recommended in prod) |
| **Monitoring & Alerting** | Monitor `PENDING` row count, `FAILED` rows, and Resilience4j circuit breaker state | Monitor Debezium Connect task state (`RUNNING`/`FAILED`), `pg_replication_slots` lag, and WAL disk usage |
| **Operational Complexity** | Low — runs inside `ledger-service` | Medium — requires `wal_level=logical`, Kafka Connect cluster, connector lifecycle management, and slot hygiene |
| **Rollback / Rollout** | Default mode | Safe dual-mode switch: toggle `OUTBOX_MODE=cdc` once connector is `RUNNING`; fall back to `polling` if needed (note potential duplicate replay; downstream consumers remain idempotent) |

## Consequences
- **Positive**: Enables progressive adoption of low-latency, zero-polling WAL CDC without breaking `v1.0.0` default local workflows or changing `LedgerEventsKafkaListener` contracts.
- **Positive**: Flyway migration `V2__enable_cdc_outbox_publication.sql` creates `nexuspay_outbox_pub` idempotently so schema and connector configuration remain decoupled (`publication.autocreate.mode=disabled`).
- **Negative**: `postgres-primary` must run with `wal_level=logical`, and operators running the `cdc` profile must monitor `nexuspay_outbox_slot` lag to prevent WAL bloat.
- **Negative**: In `cdc` mode, `outbox_events.status` remains `PENDING` because Debezium does not mutate source rows; table retention/pruning (e.g., periodic cleanup or partitioning by `occurred_at`) should be scheduled in production deployments.
