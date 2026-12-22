# DDIA, CAP Theorem & Distributed Consistency Guide

NexusPay intentionally models real-world **Designing Data-Intensive Applications (DDIA)** trade-offs rather than pretending one consistency model fits every financial workload.

## 1. CAP Posture by Service

| Service | CAP Bias | Backing Store | Consistency & Failure Strategy |
| :--- | :---: | :--- | :--- |
| `ledger-service` (`8081` / gRPC `9091`) | **CP** | PostgreSQL Primary (`5432`) | Double-entry ACID transactions, `@Version` optimistic locking, `X-Idempotency-Key` deduplication. Rejects writes with RFC 7807 `409 Conflict` / `503` rather than accepting inconsistent mutations. |
| `account-query-service` (`8082`) | **AP** | PostgreSQL Replica (`5433`) + Redis (`6379`) | CQRS eventual consistency via Kafka `ledger.events.v1`. If `ledger-service` is degraded, Resilience4j `@CircuitBreaker` + `@Bulkhead` serve cached/replica state tagged with `CAP-Mode: AP-Fallback`. |
| `HashiCorp Consul` (`8500`) | **CP** | Raft Quorum | Primary service registry for strong health/routing agreement ([ADR-002](adr/ADR-002-dual-service-registry-consul-eureka.md)). |
| `discovery-server` / Eureka (`8761`) | **AP** | Peer-to-peer + self-preservation | Reference AP registry favoring availability during network partitions ([ADR-002](adr/ADR-002-dual-service-registry-consul-eureka.md)). |
| `fraud-scoring-service` (`8085`) | **AP** | PostgreSQL + Kafka (`fraud.alerts.v1`) | Asynchronous sidecar consumer on `ledger.events.v1`. AI latency or outage never blocks ledger commits; Resilience4j circuit breaker degrades to deterministic rules ([ADR-009](adr/ADR-009-spring-ai-fraud-and-saga-orchestration.md)). |
| `saga-orchestrator-service` (`8086`) | **AP + Compensating** | PostgreSQL + Kafka (`saga.events.v1`) | Durable state machine across cross-border steps with automatic reverse compensation (`CANCEL_EXTERNAL_RAIL` -> `REFUND_SOURCE_LEDGER` -> `RELEASE_FX_QUOTE`) instead of 2PC blocking ([ADR-009](adr/ADR-009-spring-ai-fraud-and-saga-orchestration.md)). |

## 2. Avoiding Dual Writes: Transactional Outbox & Dual-Mode Relay

Writing to PostgreSQL and publishing to Kafka inside the same method creates a classic dual-write split-brain bug if the broker fails after commit. NexusPay solves this via the **Transactional Outbox** pattern ([ADR-004](adr/ADR-004-transactional-outbox-and-idempotency.md), [ADR-007](adr/ADR-007-debezium-cdc-outbox-relay.md)):

1. `ledger-service` commits account balance updates, idempotency records, and `outbox_events` rows in **one ACID transaction**.
2. **`OUTBOX_MODE=polling`** (default): `OutboxRelayPublisher` polls `PENDING` rows and publishes to Kafka `ledger.events.v1`.
3. **`OUTBOX_MODE=cdc`**: `OutboxRelayPublisher` disables itself via `@ConditionalOnProperty`; Debezium `pgoutput` streams inserts directly from PostgreSQL's logical WAL publication `nexuspay_outbox_pub` with sub-second latency and zero polling load.
4. Downstream consumers (`account-query-service`, `fraud-scoring-service`) are **idempotent** because at-least-once delivery can replay events on retries or mode switches. Poison messages route to `ledger.events.v1.dlq`.

## 3. Replication Lag & Read-Your-Writes

- `ledger-service` writes to **PostgreSQL Primary** (`5432`).
- `account-query-service` reads from **PostgreSQL Streaming Replica** (`5433`) and **Redis Master** (`6379`, cache-aside writes must target master because replicas are read-only).
- Clients needing immediate linearizable confirmation read the `201 Created` transfer response (or query `ledger-service` via REST/gRPC `GetTransferStatus`) rather than racing the AP projection.

## 4. Transport & Resilience Boundaries

- **External Edge**: `api-gateway` (`8080`, WebFlux + Redis rate limiting + JWT) and `graphql-gateway` (`8084`, Apollo Federation v2 with max depth `6` and max complexity `50`).
- **Internal Hot Path**: `grpc-contracts` / `ledger-service:9091` gRPC server ([ADR-008](adr/ADR-008-grpc-inter-service-transport.md)) with Protobuf serialization and propagated `X-Correlation-Id` / `traceparent` metadata.
- **Fault Injection**: Chaos Monkey `4.0.0` (`chaos-monkey` profile) plus Resilience4j `@CircuitBreaker`/`@Bulkhead` and Spring Boot 4 native `@Retryable`/`@ConcurrencyLimit`.
- **Virtual Threads**: Benchmarked in [`docs/benchmarks/virtual-threads-benchmark.md`](benchmarks/virtual-threads-benchmark.md) — pair `spring.threads.virtual.enabled: true` with explicit HikariCP & bulkhead bounds so virtual-thread concurrency cannot overwhelm connection pools.

## 5. Deep-Dive ADRs

Read [`ADR-001`](adr/ADR-001-spring-boot-4-and-cloud-2026.md) through [`ADR-009`](adr/ADR-009-spring-ai-fraud-and-saga-orchestration.md) for the exact context, rejected alternatives, and consequences behind each decision.
