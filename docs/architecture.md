# NexusPay Architecture Overview

NexusPay is a reference **Financial Ledger & Settlement Platform** demonstrating production-grade distributed systems patterns on **Java 21**, **Spring Boot 4.2.1**, and **Spring Cloud 2026.0.1 (Paddington)**.

## 1. High-Level System Topology

```mermaid
flowchart LR
    Client["Client Apps"] --> GW["api-gateway (8080)<br/>WebFlux + Consul LB<br/>Redis Rate Limit + CB"]

    GW -->|"/oauth2/**"| AUTH["auth-service (9000)<br/>OAuth2/OIDC + JWT"]
    GW -->|"/api/v1/ledger/**"| LEDGER["ledger-service (8081)<br/>CP Write Model"]
    GW -->|"/api/v1/accounts/**"| QUERY["account-query-service (8082)<br/>AP Read Model"]
    GW -->|"/api/v1/settlements/**"| BATCH["settlement-batch-service (8083)<br/>Spring Batch"]

    AUTH --> LDAP[("OpenLDAP (389)<br/>dc=nexuspay,dc=io")]
    AUTH --> VAULT[("HashiCorp Vault (8200)<br/>KV v2 Secrets")]

    LEDGER --> PGP[("PostgreSQL Primary (5432)<br/>RW + Outbox")]
    PGP -.->|"Streaming Replication"| PGR[("PostgreSQL Replica (5433)<br/>RO")]
    LEDGER -->|"Outbox Relay"| KAFKA[("Apache Kafka (KRaft)")]
    KAFKA -->|"ledger.events.v1"| QUERY
    QUERY -->|"Poison msgs"| DLQ[("ledger.events.v1.dlq")]
    QUERY --> PGR
    QUERY --> REDISM[("Redis Master (6379)<br/>Cache & Rate Limit")]
    REDISM -.->|"Replication"| REDISR[("Redis Replica (6380)")]
    GW --> REDISM

    BATCH --> PGP
    BATCH --> PGR

    CFG["config-server (8888)<br/>Native config-repo + Vault"] -.-> GW
    CFG -.-> AUTH
    CFG -.-> LEDGER
    CFG -.-> QUERY
    CFG -.-> BATCH
    CFG --> VAULT

    CONSUL["HashiCorp Consul (8500)<br/>Primary Registry (CP)"] -.-> GW
    EUREKA["discovery-server (8761)<br/>Eureka Reference (AP)"] -.-> CFG
```

## 2. CP Write Path vs. AP Read Path (CQRS & Transactional Outbox)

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

    L->>K: Outbox relay publishes OutboxEvent
    K->>Q: Consume event (idempotent)
    Q->>PR: Upsert read projection (replica / read DB)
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

## 3. Observability Pipeline

```mermaid
flowchart LR
    SVCS["Spring Boot Services<br/>(OTel Starter + Micrometer)"] -->|"OTLP gRPC/HTTP (4317/4318)"| OTEL["OTel Collector"]
    OTEL -->|"Traces"| JAEGER["Jaeger (16686)<br/>Zipkin compat (9411)"]
    SVCS -->|"/actuator/prometheus"| PROM["Prometheus (9090)"]
    PROM --> GRAF["Grafana (3000)"]
    JAEGER -.-> GRAF
```

## 4. Architecture Decision Records

| ADR | Title |
| --- | ----- |
| [ADR-001](adr/ADR-001-spring-boot-4-and-cloud-2026.md) | Spring Boot 4.2.1, Spring Cloud 2026.0.1 & Jackson 3 Baseline |
| [ADR-002](adr/ADR-002-dual-service-registry-consul-eureka.md) | Dual Service Registry: HashiCorp Consul (CP) + Netflix Eureka (AP) |
| [ADR-003](adr/ADR-003-cap-cp-vs-ap-cqrs-split.md) | CAP Theorem Split: CP Ledger Write Model vs. AP Account Query Read Model |
| [ADR-004](adr/ADR-004-transactional-outbox-and-idempotency.md) | Transactional Outbox & Idempotency Key Contracts |
| [ADR-005](adr/ADR-005-opentelemetry-replacing-sleuth.md) | OpenTelemetry & Micrometer Tracing Replacing Spring Cloud Sleuth |
| [ADR-006](adr/ADR-006-vault-and-ldap-zero-trust-security.md) | Zero-Trust Security with OpenLDAP, OAuth2/JWT & HashiCorp Vault |
