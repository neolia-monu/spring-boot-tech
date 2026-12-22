# ADR-009: Spring AI Fraud Scoring Sidecar & Distributed Cross-Border Saga Orchestration

- **Status**: Accepted
- **Date**: 2026-12-22
- **Extends**: [ADR-003: CAP Theorem Split — CP Ledger vs AP CQRS Read Model](ADR-003-cap-cp-vs-ap-cqrs-split.md), [ADR-004: Transactional Outbox & Idempotency Key Contracts](ADR-004-transactional-outbox-and-idempotency.md)

## Context
NexusPay's `v1.1.0` core platform separates CP double-entry writes (`ledger-service`) from AP CQRS reads (`account-query-service`) via Kafka (`ledger.events.v1`). Two enterprise capabilities are required for `v1.4.0`:

1. **Real-time fraud scoring (`#21`)** that combines deterministic compliance rules with AI anomaly evaluation without ever blocking payment writes or failing when an LLM provider is unavailable or unconfigured.
2. **Cross-border payment coordination (`#22`)** spanning FX quoting, ledger debiting, external clearing rails, and settlement completion—where partial failures require deterministic, auditable reverse compensation rather than brittle distributed 2PC locks.

## Decision

### 1. AP AI Sidecar Isolation (`fraud-scoring-service`, port `8085`)
- **Event-driven sidecar**: `fraud-scoring-service` consumes `ledger.events.v1` asynchronously under its own consumer group (`fraud-scoring-service`) and guarantees idempotency via the PostgreSQL `processed_fraud_events` table. `ledger-service` remains strictly isolated from AI latency, rate limits, or outages.
- **Hybrid scoring pipeline**:
  - **Deterministic rules (`DeterministicFraudRuleEngine`)**: high-value (`>= 10,000`), flagged keywords (`sanctioned|urgent-wire|shell`), self-transfer / round-trip flow, and burst velocity spike.
  - **Spring AI `2.1.1` `ChatClient` anomaly evaluation (`AiAnomalyEvaluator`)**: scores structured transaction features and returns JSON rationale. By default, a deterministic offline `HeuristicFraudChatModel` (`ChatModel` implementation) runs with zero API keys; activating the `openai` profile swaps in a live LLM provider via Vault-managed `OPENAI_API_KEY`.
- **Resilience & graceful degradation**: `AiAnomalyEvaluator` is wrapped in Resilience4j `@CircuitBreaker(name = "fraudAiModel")`. When the AI model times out, returns malformed JSON, or opens the circuit, scoring falls back transparently to pure deterministic scoring (`aiDegraded = true`, `modelUsed = "deterministic-fallback"`).
- **Alerting & observability**: Scores `>= alertThreshold` (default `60`) are persisted to `fraud_alerts` and emitted to `fraud.alerts.v1` with `X-Correlation-Id` and W3C `traceparent` headers. Micrometer exports `nexuspay_fraud_alerts_total` and `nexuspay_fraud_score`.

### 2. Orchestrated Cross-Border Saga (`saga-orchestrator-service`, port `8086`)
- **Durable PostgreSQL state machine**: `cross_border_sagas`, `saga_step_logs`, and `saga_idempotency_keys` persist every forward and compensating step with correlation/trace headers and optimistic locking (`version`).
- **Idempotency**: `POST /api/v1/sagas/cross-border` honors `X-Idempotency-Key` (replaying matching requests and rejecting conflicting payloads with HTTP `409 Conflict`). Ledger debit and refund steps derive deterministic keys (`saga-{id}-debit`, `saga-{id}-refund`).
- **Forward execution & resilience**:
  1. `RESERVE_FX_QUOTE`
  2. `DEBIT_SOURCE_LEDGER`
  3. `CLEAR_EXTERNAL_RAIL` (protected by **Spring Boot 4 native `@Retryable`** from `org.springframework.resilience.annotation` + **Resilience4j `@CircuitBreaker`**, plus optional `chaos-monkey` profile)
  4. `COMPLETE_SETTLEMENT` (emits `SAGA_COMPLETED` to `saga.events.v1`)
- **Automatic reverse compensation**: On any forward failure, executed steps are undone in strict reverse order: `CANCEL_EXTERNAL_RAIL` (only if cleared) → `REFUND_SOURCE_LEDGER` (if debited) → `RELEASE_FX_QUOTE` (if reserved), transitioning the saga to `COMPENSATED` and emitting `SAGA_COMPENSATED` to `saga.events.v1`. `POST /api/v1/sagas/{id}/recover` re-drives incomplete/failed sagas from durable DB state.

## Trade-Off Analysis: Saga Orchestration vs Choreography

| Dimension | Orchestration (`saga-orchestrator-service`) | Event Choreography |
| :--- | :--- | :--- |
| **Visibility & Auditability** | Single durable state machine (`cross_border_sagas` + `saga_step_logs`) gives exact step history and failure point | Fragmented across multiple services and topics; debugging requires correlating distributed traces |
| **Compensation Ordering** | Guaranteed reverse-order execution controlled centrally (`CANCEL_RAIL → REFUND → RELEASE_FX`) | Implicit via chained compensating events; prone to race conditions and partial-failure drift |
| **Coupling** | Participants expose clean contracts; orchestrator knows workflow topology | Looser participant coupling, but domain logic becomes implicitly coupled via event contracts |
| **Risk / Bottleneck** | Orchestrator is a logical coordination point (mitigated by stateless app + durable PostgreSQL + replicas) | No central coordinator, but cyclic event dependencies ("event soup") grow quickly beyond 3 steps |
| **Recovery** | Explicit `POST /api/v1/sagas/{id}/recover` replays safe idempotent steps from DB state | Requires manual dead-letter replays across multiple services |

**Why Orchestration won for Cross-Border Settlements**: Regulated financial workflows have strict ordering, idempotency, and audit requirements where explicit compensation state outweighs the minor centralization cost. Meanwhile, fraud scoring uses **choreography** (consuming `ledger.events.v1` passively) because it is an AP analytical sidecar that must never block or coordinate the write path.

## Consequences
- **Positive**: Zero external API keys required for local development or CI/CD; Testcontainers ITs exercise the full Spring AI `ChatClient`, Kafka, PostgreSQL, and Flyway pipelines offline.
- **Positive**: Payment write latency and availability are unaffected by AI model failures or slow external clearing rails.
- **Negative**: Additional operational footprint (two lightweight Spring Boot services, two Kafka topics `fraud.alerts.v1` and `saga.events.v1`, and dedicated Flyway schemas).
- **Negative**: Live LLM deployments under the `openai` profile require prompt-injection guardrails, PII redaction, and token/cost budgets monitored separately from deterministic rules.
