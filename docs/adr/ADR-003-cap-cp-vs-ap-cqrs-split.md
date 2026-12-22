# ADR-003: CAP Theorem Split — CP Ledger Write Model vs. AP Account Query Read Model

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
Financial ledgers cannot tolerate double-spends or lost updates, yet customer-facing balance reads demand low latency and high availability even when write nodes undergo maintenance or partitions.

## Decision
Apply **CQRS** to separate write and read consistency requirements:
- **`ledger-service` (CP)**: Writes strictly to PostgreSQL Primary (`5432`) using optimistic locking (`@Version`), double-entry invariants, and idempotency keys. Under a partition from the primary, writes fail safely rather than accept inconsistent mutations.
- **`account-query-service` (AP)**: Consumes `ledger.events.v1` from Kafka into denormalized projections served from the PostgreSQL Read Replica (`5433`) and Redis cache-aside (`6379`). Returns balance version/freshness metadata so clients understand eventual consistency.

## Consequences
- Positive: Strong consistency for money movement; resilient, scalable reads.
- Negative: Eventual consistency lag between write commit and query visibility; requires reconciliation (`settlement-batch-service`).
