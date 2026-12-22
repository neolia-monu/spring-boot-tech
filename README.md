# NexusPay — Financial Ledger & Settlement Platform

Reference microservices architecture built on **Java 21**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1 (Paddington)**, and **Jackson 3**, demonstrating **DDIA / CAP theorem trade-offs**, **Twelve-Factor App** principles, **zero-trust security (OpenLDAP + OAuth2/JWT + Vault)**, **OpenTelemetry observability**, and **strict TDD** (`test:` before `feat:`).

> **Note:** Active development milestone is **v0.1.0** (Foundation). Downstream business services arrive in milestones `v0.2.0`–`v1.0.0`.

## Architecture Overview

See [docs/architecture.md](docs/architecture.md) for full Mermaid diagrams (system topology, CQRS/outbox flow, and observability pipeline) and [docs/adr/](docs/adr/) for Architecture Decision Records (`ADR-001`–`ADR-006`).

```
Clients -> API Gateway (8080, WebFlux + Consul LB + Redis Rate Limit + Resilience4j CB)
             ├── Auth Service (9000, OpenLDAP + OAuth2/OIDC + JWT + Vault)
             ├── Ledger Service [CP] (8081, Postgres Primary, Optimistic Lock, Idempotency, Outbox -> Kafka)
             ├── Account Query Service [AP] (8082, Postgres Replica, Redis Cache-Aside, CQRS + DLQ)
             └── Settlement Batch Service (8083, Spring Batch JDBC Reconciliation)

Platform Infrastructure:
  Config Server (8888, Native config-repo + Vault KV v2)
  Service Discovery: HashiCorp Consul (8500, primary) + Eureka Server (8761, reference)
  Observability: OTel Collector -> Jaeger (16686, Zipkin compat) + Prometheus (9090) + Grafana (3000)
```

## Module Table

| Module | Status | Port | Responsibility |
| ------ | ------ | ---- | -------------- |
| `common-lib` | **M1 (v0.1.0)** | — | Shared API constants (`/api/v1`), correlation headers, RFC 7807 `ApiProblemFactory`, `OutboxEvent`, `IdempotencyRecord`, domain exceptions (Jackson 3) |
| `config-server` | **M1 (v0.1.0)** | `8888` | Spring Cloud Config Server serving `config-repo/` (native) + HashiCorp Vault KV v2 profile |
| `discovery-server` | **M1 (v0.1.0)** | `8761` | Netflix Eureka Server dual-registry reference alongside HashiCorp Consul |
| `auth-service` | Planned (`v0.2.0`) | `9000` | OpenLDAP-backed OAuth2 Authorization Server issuing Vault-signed JWTs |
| `api-gateway` | Planned (`v0.2.0`) | `8080` | Reactive gateway: Consul LB, Redis rate limiter, Resilience4j CB, API versioning |
| `ledger-service` | Planned (`v0.3.0`) | `8081` | **CP** double-entry ledger: `@Version`, idempotency keys, transactional outbox to Kafka |
| `account-query-service` | Planned (`v0.3.0`) | `8082` | **AP** read projection: Postgres replica, Redis cache-aside, CQRS consumer + DLQ |
| `settlement-batch-service` | Planned (`v0.4.0`) | `8083` | Fault-tolerant Spring Batch reconciliation & settlement reporting |

## Roadmap

- **v0.1.0** — Governance, ADRs, parent POM, `common-lib`, `config-server` + `config-repo/`, `discovery-server`, replicated Docker Compose stack
- **v0.2.0** — `auth-service`, `api-gateway`, end-to-end secured routing & trace propagation
- **v0.3.0** — `ledger-service` (CP), `account-query-service` (AP), distributed tracing & structured JSON logs across HTTP + Kafka
- **v0.4.0** — `settlement-batch-service`, Chaos Monkey 4.0.0 assaults, multi-stage Dockerfiles & GitHub Actions CI
- **v1.0.0** — Full-stack verification, CHANGELOG, README polish & release
- **Future Roadmap** — Debezium CDC outbox, gRPC transport, Helm + Istio, GraphQL federation, Virtual Threads benchmarks, Spring AI fraud scoring

## DDIA / CAP & Twelve-Factor Mapping

| Principle | Where Applied |
| --------- | ------------- |
| **CAP: CP Write Path** | `ledger-service` + PostgreSQL Primary + optimistic locking + idempotency keys |
| **CAP: AP Read Path** | `account-query-service` + PostgreSQL Read Replica + Redis cache-aside + CQRS eventual consistency |
| **Transactional Outbox** | `OutboxEvent` contract in `common-lib` -> atomic write + Kafka relay (`ledger.events.v1`) |
| **Dual Registry (CP vs AP)** | Consul (Raft, CP, primary) vs Eureka (gossip/self-preservation, AP, reference) |
| **12-Factor III (Config)** | `config-server` + `config-repo/` + HashiCorp Vault KV v2 |
| **12-Factor IV (Backing Services)** | Replicated Postgres, Redis, Kafka, Vault, OpenLDAP via Docker Compose |
| **12-Factor VI (Stateless)** | JWT auth, Redis rate limiting, externalized state |
| **12-Factor X (Dev/Prod Parity)** | Local replicated stack + Testcontainers 2.x integration tests |
| **12-Factor XI (Logs & Telemetry)** | OpenTelemetry Collector, Jaeger/Zipkin, Prometheus, Grafana |

## Prerequisites

- **Java 21 LTS**
- **Maven 3.9+**
- **Docker** + **Docker Compose** (`docker-compose`)
- **GitHub CLI (`gh`)** (optional, for issues/project board)

## Quick Start

### 1. Build & Verify (Unit + Integration Tests)

```powershell
mvn verify
```

### 2. Validate & Start Replicated Infrastructure

```powershell
docker-compose config
docker-compose up -d
```

Key local UIs & endpoints:

| Service | URL | Notes |
| ------- | --- | ----- |
| HashiCorp Consul | http://localhost:8500 | Primary service registry |
| HashiCorp Vault | http://localhost:8200 | Dev root token: `nexuspay-dev-token` |
| Kafka UI | http://localhost:8090 | Topics & consumer groups |
| Jaeger UI | http://localhost:16686 | Distributed traces (OTLP + Zipkin compat) |
| Prometheus | http://localhost:9090 | Metrics scraping |
| Grafana | http://localhost:3000 | Pre-provisioned Prometheus datasource (`admin`/`admin`) |
| PostgreSQL Primary / Replica | `localhost:5432` / `localhost:5433` | Streaming replication |
| Redis Master / Replica | `localhost:6379` / `localhost:6380` | Replication enabled |
| OpenLDAP | `ldap://localhost:389` | Base DN: `dc=nexuspay,dc=io` |

### 3. Run M1 Services Locally

```powershell
mvn -pl config-server spring-boot:run
mvn -pl discovery-server spring-boot:run
```

- Config Server health: http://localhost:8888/actuator/health
- Eureka Dashboard: http://localhost:8761

### 4. Set Up the GitHub Projects V2 Kanban Board

Because standard `gh` tokens do not include the `project` scope by default, grant it once and run the idempotent setup script:

```powershell
gh auth refresh -s project
.\scripts\setup-github-project.ps1
```

## Contributing & License

See [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and [SECURITY.md](SECURITY.md). Released under the [MIT License](LICENSE).
