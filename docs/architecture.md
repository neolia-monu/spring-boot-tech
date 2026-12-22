# NexusPay Architecture Overview

NexusPay is a reference **Financial Ledger & Settlement Platform** demonstrating production-grade distributed systems patterns on **Java 21 LTS**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1 (Paddington)**, and **Spring AI 2.1.1**.

## 1. High-Level System Topology

```mermaid
flowchart LR
    Client["Client Apps"] --> GW["api-gateway (8080)<br/>WebFlux + Consul LB<br/>Redis Rate Limit + CB"]
    Client --> GQL["graphql-gateway (8084)<br/>Apollo Federation v2<br/>Depth/Complexity Limits"]

    GW -->|"/oauth2/**"| AUTH["auth-service (9000)<br/>OAuth2/OIDC + JWT"]
    GW -->|"/api/v1/ledger/**"| LEDGER["ledger-service (8081 / gRPC 9091)<br/>CP Write Model"]
    GW -->|"/api/v1/accounts/**"| QUERY["account-query-service (8082)<br/>AP Read Model"]
    GW -->|"/api/v1/settlements/**"| BATCH["settlement-batch-service (8083)<br/>Spring Batch 6"]
    GW -->|"/api/v1/fraud/**"| FRAUD["fraud-scoring-service (8085)<br/>Spring AI Sidecar (AP)"]
    GW -->|"/api/v1/sagas/**"| SAGA["saga-orchestrator-service (8086)<br/>Cross-Border Saga"]

    GQL --> LEDGER
    GQL --> QUERY
    GQL --> BATCH
    QUERY -.->|"Optional gRPC (grpc-contracts)"| LEDGER

    AUTH --> LDAP[("OpenLDAP (389)<br/>dc=nexuspay,dc=io")]
    AUTH --> VAULT[("HashiCorp Vault (8200)<br/>KV v2 Secrets")]

    LEDGER --> PGP[("PostgreSQL Primary (5432)<br/>RW + Outbox / WAL CDC")]
    PGP -.->|"Streaming Replication"| PGR[("PostgreSQL Replica (5433)<br/>RO")]
    LEDGER -->|"Polling or Debezium CDC"| KAFKA[("Apache Kafka (KRaft)")]
    KAFKA -->|"ledger.events.v1"| QUERY
    KAFKA -->|"ledger.events.v1"| FRAUD
    FRAUD -->|"fraud.alerts.v1"| KAFKA
    SAGA -->|"saga.events.v1"| KAFKA
    QUERY -->|"Poison msgs"| DLQ[("ledger.events.v1.dlq")]
    QUERY --> PGR
    QUERY --> REDISM[("Redis Master (6379)<br/>Cache & Rate Limit")]
    REDISM -.->|"Replication"| REDISR[("Redis Replica (6380)")]
    GW --> REDISM

    BATCH --> PGP
    BATCH --> PGR
    FRAUD --> PGP
    SAGA --> PGP

    CFG["config-server (8888)<br/>Native config-repo + Vault"] -.-> GW
    CFG -.-> GQL
    CFG -.-> AUTH
    CFG -.-> LEDGER
    CFG -.-> QUERY
    CFG -.-> BATCH
    CFG -.-> FRAUD
    CFG -.-> SAGA
    CFG --> VAULT

    CONSUL["HashiCorp Consul (8500)<br/>Primary Registry (CP)"] -.-> GW
    EUREKA["discovery-server (8761)<br/>Eureka Reference (AP)"] -.-> CFG
```

## 2. Complete 13-Module Catalog

| Module | Type | HTTP / gRPC Port | CAP Role | Responsibility |
| :--- | :--- | :--- | :---: | :--- |
| `common-lib` | Library JAR | — | — | Shared API constants (`/api/v1`), correlation headers, RFC 7807 `ApiProblemFactory`, `OutboxEvent`, `IdempotencyRecord`, domain exceptions (Jackson 3) |
| `grpc-contracts` | Library JAR | — | — | Protobuf & `grpc-java` contracts (`LedgerGrpcService`: `GetAccountBalance`, `GetTransferStatus`, `CheckSufficientFunds`) |
| `config-server` | Service | `8888` | CP/Config | Spring Cloud Config Server serving `config-repo/` (`native`) + HashiCorp Vault KV v2 (`vault`) |
| `discovery-server` | Service | `8761` | AP | Netflix Eureka Server reference registry alongside HashiCorp Consul (CP) |
| `auth-service` | Service | `9000` | CP | OpenLDAP (`dc=nexuspay,dc=io`) backed OAuth2 RS256 JWT issuer |
| `api-gateway` | Service | `8080` | Edge | WebFlux gateway: Consul `lb://` routing, Redis rate limiter, Resilience4j CB, JWT validation, `X-API-Version: v1` |
| `ledger-service` | Service | `8081` / `9091` | **CP** | Double-entry ledger: `@Version` optimistic lock, `X-Idempotency-Key`, dual-mode outbox (`polling\|cdc` via Debezium WAL), gRPC server, Chaos Monkey `4.0.0` |
| `account-query-service` | Service | `8082` | **AP** | CQRS read model: Postgres replica, Redis cache-aside, Kafka consumer + DLQ, REST/gRPC client toggle, `CAP-Mode: AP-Fallback` |
| `settlement-batch-service` | Service | `8083` | Batch | Spring Batch 6 chunked settlement/reconciliation with skip/retry, Micrometer metrics, Chaos Monkey `4.0.0` |
| `graphql-gateway` | Service | `8084` | Edge | Apollo Federation v2 gateway (`_entities`, `_service { sdl }`), depth (`6`) & complexity (`50`) guards, JWT + Resilience4j CB |
| `fraud-scoring-service` | Service | `8085` | **AP** | Spring AI `2.1.1` hybrid fraud scoring sidecar (deterministic rules + `ChatClient`), consumes `ledger.events.v1`, emits `fraud.alerts.v1` |
| `saga-orchestrator-service` | Service | `8086` | **AP+Comp** | Durable PostgreSQL cross-border saga orchestrator with automatic reverse compensation and `saga.events.v1` events |
| `status-monitor-service` | Service *(internal ops only)* | `8095` | Ops | Internal-only SRE health & status monitor (not routed via `api-gateway`), virtual-thread polling across 10 services, incident log, Prometheus gauges, offline UI |

## 3. CP Write Path vs. AP Read Path (CQRS & Transactional Outbox)

```mermaid
sequenceDiagram
    participant C as Client
    participant G as api-gateway
    participant L as ledger-service (CP)
    participant PG as Postgres Primary
    participant K as Kafka (ledger.events.v1)
    participant Q as account-query-service (AP)
    participant R as Redis Cache
    participant PR as Postgres Replica

    C->>G: POST /api/v1/ledger/transfers<br/>Authorization: Bearer JWT<br/>X-Idempotency-Key: uuid
    G->>G: Validate JWT, Rate Limit, Circuit Breaker
    G->>L: Forward + X-Correlation-Id + traceparent
    L->>PG: BEGIN TX: check idempotency key,<br/>debit/credit (@Version), insert OutboxEvent
    PG-->>L: COMMIT
    L-->>G: 201 Created
    G-->>C: 201 Created

    L->>K: Polling relay or Debezium WAL CDC
    K->>Q: Consume event (idempotent)
    Q->>PR: Upsert read projection
    Q->>R: Invalidate/refresh balance cache key

    C->>G: GET /api/v1/accounts/{id}
    G->>Q: Forward request
    Q->>R: Cache-aside lookup
    alt Cache miss
        Q->>PR: Query projection
        Q->>R: Populate cache with TTL
    end
    Q-->>C: 200 OK (balance + version + freshness)
```

## 4. Observability Pipeline

```mermaid
flowchart LR
    SVCS["Spring Boot Services<br/>(OTel Starter + Micrometer + Logstash JSON)"] -->|"OTLP gRPC/HTTP (4317/4318)"| OTEL["OTel Collector"]
    OTEL -->|"Traces"| JAEGER["Jaeger (16686)<br/>Zipkin compat (9411)"]
    SVCS -->|"/actuator/prometheus"| PROM["Prometheus (9090)"]
    PROM --> GRAF["Grafana (3000)"]
    JAEGER -.-> GRAF
```

## 5. Deployment & Service Mesh

See [`deploy/helm/nexuspay/README.md`](../deploy/helm/nexuspay/README.md) for the umbrella Helm v3 chart covering all 10 runnable services, non-root security contexts, Actuator probes, graceful shutdown (`30s`), HPA, PDB, and optional Istio manifests (`STRICT` mTLS, `ISTIO_MUTUAL`, 90/10 canary split with retries/timeouts).

## 6. Architecture Decision Records

| ADR | Title |
| :--- | :--- |
| [ADR-001](adr/ADR-001-spring-boot-4-and-cloud-2026.md) | Spring Boot 4.2.1, Spring Cloud 2026.0.1 & Jackson 3 Baseline |
| [ADR-002](adr/ADR-002-dual-service-registry-consul-eureka.md) | Dual Service Registry: HashiCorp Consul (CP) + Netflix Eureka (AP) |
| [ADR-003](adr/ADR-003-cap-cp-vs-ap-cqrs-split.md) | CAP Theorem Split: CP Ledger Write Model vs. AP Account Query Read Model |
| [ADR-004](adr/ADR-004-transactional-outbox-and-idempotency.md) | Transactional Outbox & Idempotency Key Contracts |
| [ADR-005](adr/ADR-005-opentelemetry-replacing-sleuth.md) | OpenTelemetry & Micrometer Tracing Replacing Spring Cloud Sleuth |
| [ADR-006](adr/ADR-006-vault-and-ldap-zero-trust-security.md) | Zero-Trust Security with OpenLDAP, OAuth2/JWT & HashiCorp Vault |
| [ADR-007](adr/ADR-007-debezium-cdc-outbox-relay.md) | Dual-Mode Outbox Relay: Polling vs Debezium WAL CDC |
| [ADR-008](adr/ADR-008-grpc-inter-service-transport.md) | gRPC Inter-Service Transport & Correlation Propagation *(v1.2.0)* |
| [ADR-009](adr/ADR-009-spring-ai-fraud-and-saga-orchestration.md) | Spring AI Fraud Sidecar Isolation & Distributed Saga Orchestration *(v1.4.0)* |
| [ADR-010](adr/ADR-010-multicloud-free-tier-and-internal-status-monitor.md) | Multi-Cloud Free-Tier Terraform IaC (AWS/GCP) & Internal Status Monitor *(v2.1.0–v2.3.0)* |
