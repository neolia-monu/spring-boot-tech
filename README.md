# NexusPay — Financial Ledger & Settlement Platform

[![CI](https://github.com/neolia-monu/spring-boot-tech/actions/workflows/ci.yml/badge.svg)](https://github.com/neolia-monu/spring-boot-tech/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/neolia-monu/spring-boot-tech)](https://github.com/neolia-monu/spring-boot-tech/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Reference microservices architecture built on **Java 21 LTS**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1 (Paddington)**, and **Jackson 3**, demonstrating **DDIA / CAP theorem trade-offs**, **Twelve-Factor App** principles, **zero-trust security (OpenLDAP + OAuth2/JWT + Vault)**, **Chaos Monkey 4.0.0 resilience**, **OpenTelemetry observability**, and **strict TDD** (`test:` before `feat:`).

## Architecture Overview

See [docs/architecture.md](docs/architecture.md) for full Mermaid diagrams (system topology, CQRS/outbox flow, and observability pipeline) and [docs/adr/](docs/adr/) for Architecture Decision Records (`ADR-001`–`ADR-007`).

```
Clients -> api-gateway (8080, WebFlux + Consul LB + Redis Rate Limit + Resilience4j CB)
             ├── auth-service (9000, OpenLDAP + OAuth2/RS256 JWT + Vault)
             ├── ledger-service [CP] (8081, Postgres Primary, Optimistic Lock, Idempotency, Outbox -> Kafka)
             ├── account-query-service [AP] (8082, Postgres Replica, Redis Cache-Aside, CQRS + DLQ)
             └── settlement-batch-service (8083, Spring Batch 6 Reconciliation & Chaos Resilience)

Platform Infrastructure:
  config-server (8888, Native config-repo + Vault KV v2)
  Service Discovery: HashiCorp Consul (8500, primary) + discovery-server / Eureka (8761, reference)
  Observability: OTel Collector -> Jaeger (16686, Zipkin compat) + Prometheus (9090) + Grafana (3000)
```

## Module Table (All 8 Modules — `v1.1.0`)

| Module | Release | Port | Responsibility |
| ------ | ------- | ---- | -------------- |
| `common-lib` | `v0.1.0` | — | Shared API constants (`/api/v1`), correlation headers, RFC 7807 `ApiProblemFactory`, `OutboxEvent`, `IdempotencyRecord`, domain exceptions (Jackson 3) |
| `config-server` | `v0.1.0` | `8888` | Spring Cloud Config Server serving `config-repo/` (native) + HashiCorp Vault KV v2 profile |
| `discovery-server` | `v0.1.0` | `8761` | Netflix Eureka Server dual-registry reference alongside HashiCorp Consul |
| `auth-service` | `v0.2.0` | `9000` | OpenLDAP (`dc=nexuspay,dc=io`) backed OAuth2 RS256 JWT issuer with Vault-configurable signing keys |
| `api-gateway` | `v0.2.0` | `8080` | WebFlux gateway: Consul `lb://` routing, Redis rate limiter, Resilience4j CB (RFC 7807 503 fallback), JWT validation, `X-API-Version: v1` |
| `ledger-service` | `v0.3.0` / `v1.1.0` | `8081` | **CP** double-entry ledger: `@Version` optimistic locking, `X-Idempotency-Key`, dual-mode transactional outbox (`OUTBOX_MODE=polling\|cdc`, Debezium WAL CDC + `OutboxModeHealthIndicator`), Boot 4 native resilience + Chaos Monkey `4.0.0` |
| `account-query-service` | `v0.3.0` | `8082` | **AP** read projection: Postgres replica, Redis cache-aside, CQRS consumer + DLQ (`ledger.events.v1.dlq`), CB + Bulkhead stale-cache fallback (`CAP-Mode: AP-Fallback`), structured JSON logs |
| `settlement-batch-service` | `v0.4.0` | `8083` | Fault-tolerant Spring Batch 6 chunked daily settlement & reconciliation job with skip/retry, Micrometer metrics, REST API, and Chaos Monkey `4.0.0` resilience demo |

## Verified Test Summary

Full 8-module reactor `mvn -B verify`: **77 passed, 0 failed, 0 errors, 0 skipped** (**64 unit + 13 real Testcontainers 2.0.5 ITs**):

| Module | Unit | Integration Tests (Testcontainers 2.0.5) |
| ------ | ---- | ---------------------------------------- |
| `common-lib` | 9 | — |
| `config-server` | 3 | 1 (`VaultConfigIntegrationIT` — `hashicorp/vault:1.18`) |
| `discovery-server` | 2 | — |
| `auth-service` | 9 | 3 (`AuthServiceOpenLdapIT` — `osixia/openldap:1.5.0`) |
| `api-gateway` | 8 | 1 (`RedisRateLimiterIT` — `redis:7-alpine`) |
| `ledger-service` | 16 | 3 (`LedgerServiceIntegrationIT` 2 + `DebeziumOutboxCdcIT` 1 — `postgres:16-alpine` + `apache/kafka:3.9.0` + `quay.io/debezium/connect:2.7.3.Final`) |
| `account-query-service` | 10 | 1 (`AccountQueryServiceIntegrationIT` — `postgres:16-alpine` + `redis:7-alpine` + `apache/kafka:3.9.0`) |
| `settlement-batch-service` | 7 | 4 (`DailySettlementJobIT` 3 + `ChaosResilienceIntegrationIT` 1 — `postgres:16-alpine` + Chaos Monkey `4.0.0`) |

## Releases, Milestones & Future Roadmap

- **[Releases](https://github.com/neolia-monu/spring-boot-tech/releases)**: `v0.1.0` · `v0.2.0` · `v0.3.0` · `v0.4.0` · `v1.0.0` · `v1.1.0`
- **[Milestones](https://github.com/neolia-monu/spring-boot-tech/milestones)**: Completed `v0.1.0`–`v1.1.0` (issues #1–#16)
- **[Future Roadmap](https://github.com/neolia-monu/spring-boot-tech/issues?q=is%3Aopen+label%3Aroadmap-future)** (open for contributions — issues #17–#22):
  - #17 gRPC Inter-Service Transport
  - #18 Kubernetes Helm Charts & Istio Service Mesh
  - #19 GraphQL Federation Gateway
  - #20 Java 21 Virtual Threads Load Benchmark
  - #21 Spring AI Real-Time Fraud Scoring Agent
  - #22 Distributed Saga Orchestrator & Compensation Engine for Cross-Border Settlements

## DDIA / CAP & Twelve-Factor Mapping

| Principle | Where Applied |
| --------- | ------------- |
| **CAP: CP Write Path** | `ledger-service` (`8081`) + PostgreSQL Primary + `@Version` optimistic locking + `X-Idempotency-Key` |
| **CAP: AP Read Path** | `account-query-service` (`8082`) + PostgreSQL Read Replica + Redis cache-aside + CQRS eventual consistency + `CAP-Mode: AP-Fallback` |
| **Transactional Outbox** | `OutboxEvent` contract in `common-lib` -> atomic write + dual-mode relay (`OutboxRelayPublisher` polling default or Debezium WAL CDC via `OUTBOX_MODE=cdc`) -> Kafka `ledger.events.v1` (+ `ledger.events.v1.dlq`); see [ADR-004](docs/adr/ADR-004-transactional-outbox-and-idempotency.md) & [ADR-007](docs/adr/ADR-007-debezium-cdc-outbox-relay.md) |
| **Dual Registry (CP vs AP)** | Consul (Raft, CP, primary) vs Eureka (gossip/self-preservation, AP, reference) |
| **Chaos & Resilience** | Chaos Monkey `4.0.0` (`chaos-monkey` profile), Resilience4j `@CircuitBreaker`/`@Bulkhead`, Boot 4 native `@Retryable`/`@ConcurrencyLimit` |
| **12-Factor III (Config)** | `config-server` (`8888`) + `config-repo/` + HashiCorp Vault KV v2 |
| **12-Factor IV (Backing Services)** | Replicated Postgres, Redis, Kafka, Vault, OpenLDAP via `docker-compose.yml` |
| **12-Factor VI (Stateless)** | RS256 JWT auth, Redis rate limiting, externalized state |
| **12-Factor X (Dev/Prod Parity)** | Local replicated stack, multi-stage Dockerfiles (`docker/dockerfiles/`), Testcontainers 2.0.5 ITs |
| **12-Factor XI (Logs & Telemetry)** | Structured JSON (`logstash`) logs, OpenTelemetry Collector, Jaeger/Zipkin, Prometheus, Grafana |

## Prerequisites

- **Java 21 LTS**
- **Maven 3.9+**
- **Docker** + **Docker Compose** (`docker-compose`)
- **GitHub CLI (`gh`)** (optional, for issues/project board)

## Quick Start

### 1. Build & Verify All 8 Modules (Unit + Testcontainers ITs)

```powershell
mvn -B verify
```

### 2. Validate & Start Replicated Infrastructure

```powershell
docker-compose config --quiet
docker-compose up -d

# Optional: enable Debezium WAL CDC outbox relay (connect REST API on http://localhost:8085)
docker-compose --profile cdc config --quiet
docker-compose --profile cdc up -d
# Start ledger-service with OUTBOX_MODE=cdc (disables polling, streams via WAL)
$env:OUTBOX_MODE = "cdc"
```

Key local UIs & endpoints:

| Service | URL | Notes |
| ------- | --- | ----- |
| HashiCorp Consul | http://localhost:8500 | Primary service registry |
| HashiCorp Vault | http://localhost:8200 | Dev root token: `nexuspay-dev-token` |
| Kafka UI | http://localhost:8090 | Topics & consumer groups |
| Jaeger UI | http://localhost:16686 | Distributed traces (OTLP + Zipkin compat) |
| Prometheus | http://localhost:9090 | Metrics scraping (`/actuator/prometheus`) |
| Grafana | http://localhost:3000 | Pre-provisioned Prometheus & Jaeger datasources (`admin`/`admin`) |
| PostgreSQL Primary / Replica | `localhost:5432` / `localhost:5433` | Streaming replication |
| Redis Master / Replica | `localhost:6379` / `localhost:6380` | Replication enabled (writes target master `6379`) |
| OpenLDAP | `ldap://localhost:389` | Base DN: `dc=nexuspay,dc=io` |

### 3. Build Multi-Stage Service Container Images

See [docker/dockerfiles/README.md](docker/dockerfiles/README.md) for using the shared Java 21 multi-stage `docker/dockerfiles/service.Dockerfile` across all 7 runnable services.

### 4. Run Chaos Monkey Resilience Demo

Toggle Chaos Monkey `4.0.0` assaults on `ledger-service`, `account-query-service`, or `settlement-batch-service` (started with `--spring.profiles.active=chaos-monkey`) and inspect circuit breaker health/metrics:

```powershell
.\scripts\chaos-demo.ps1
```

### 5. Set Up the GitHub Projects V2 Kanban Board

Because standard `gh` tokens do not include the `project` scope by default, grant it once and run the idempotent setup script:

```powershell
gh auth refresh -s project
.\scripts\setup-github-project.ps1
```

## Contributing & License

See [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [SECURITY.md](SECURITY.md), and [CHANGELOG.md](CHANGELOG.md). Released under the [MIT License](LICENSE).
