# NexusPay — Financial Ledger & Settlement Platform

[![CI](https://github.com/neolia-monu/spring-boot-tech/actions/workflows/ci.yml/badge.svg)](https://github.com/neolia-monu/spring-boot-tech/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/neolia-monu/spring-boot-tech)](https://github.com/neolia-monu/spring-boot-tech/releases)
[![Java 21](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://openjdk.org/jeps/444)
[![Spring Boot 4.2.1](https://img.shields.io/badge/Spring%20Boot-4.2.1-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![Tests](https://img.shields.io/badge/tests-135%2F135%20passing-brightgreen.svg)](docs/testing.md)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Cloud-native reference microservices platform on **Java 21**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1 (Paddington)**, and **Spring AI 2.1.1** demonstrating **DDIA / CAP trade-offs**, **Transactional Outbox + Debezium WAL CDC**, **gRPC**, **Apollo Federation v2 GraphQL**, **Distributed Sagas**, **Zero-Trust Security**, **Kubernetes Helm/Istio**, and **Twelve-Factor App** practices.

## Topology at a Glance

```text
Clients ─▶ api-gateway (8080) & graphql-gateway (8084, Apollo Federation v2)
             ├─▶ auth-service (9000)              OpenLDAP + OAuth2/RS256 JWT + Vault
             ├─▶ ledger-service (8081 / gRPC 9091) CP double-entry + Outbox/CDC ─▶ Kafka
             ├─▶ account-query-service (8082)     AP CQRS projection + Redis cache-aside + DLQ
             ├─▶ settlement-batch-service (8083)  Spring Batch 6 + Chaos Monkey 4.0.0
             ├─▶ fraud-scoring-service (8085)     Spring AI AP sidecar ─▶ fraud.alerts.v1
             └─▶ saga-orchestrator-service (8086) Cross-border saga + compensation ─▶ saga.events.v1
Platform: config-server (8888) · Consul (8500) · Eureka (8761) · status-monitor-service (8095, internal ops only)
Observability: OTel → Jaeger (16686) · Prometheus (9090) · Provisioned Grafana (3000)
```

## Quick Start (macOS / Linux / Windows)

**Prerequisites:** Java 21 LTS · Docker & Docker Compose (Maven is bundled via `./mvnw` / `.\mvnw.cmd`).

### 1. Build & Verify All Modules (Unit + Testcontainers 2.0.5 ITs)

```bash
# macOS / Linux
./mvnw -B verify

# Windows (PowerShell)
.\mvnw.cmd -B verify
```

### 2. Start Replicated Local Infrastructure

```bash
# macOS / Linux (add --cdc for Debezium WAL outbox relay)
./scripts/dev-up.sh
# or via Makefile: make infra-up  |  make infra-cdc-up  |  make infra-down

# Windows (PowerShell)
docker-compose config --quiet; docker-compose up -d
```

### 3. Run Benchmarks, Chaos Demo, or Validate Helm/Istio

```bash
java perf/VirtualThreadsBench.java          # Zero-dependency Java 21 benchmark
./scripts/chaos-demo.sh status              # Windows: .\scripts\chaos-demo.ps1
make helm-lint                              # Lint & template-render Helm + Istio charts
```

Local UIs: **Consul** `:8500` · **Vault** `:8200` (`nexuspay-dev-token`) · **Kafka UI** `:8090` · **Jaeger** `:16686` · **Prometheus** `:9090` · **Grafana** `:3000` (`admin`/`admin`).

## Documentation & Deep Dives

| Guide | What It Covers |
| :--- | :--- |
| [Architecture](docs/architecture.md) | Full 13-module catalog, Mermaid diagrams, and `ADR-001`–`ADR-010` |
| [DDIA & CAP](docs/ddia-and-cap.md) | CP vs AP splits, Transactional Outbox/CDC, Sagas, and transport boundaries |
| [Twelve-Factor Audit](docs/twelve-factor.md) | Honest compliance audit of Factors I–XII with repo file evidence |
| [Testing Guide](docs/testing.md) | Cross-platform test commands, 13-module Testcontainers 2.0.5 matrix (`135/135`) |
| [Performance Testing](docs/performance-testing.md) | Tech-agnostic schema, k6 suites, `RegressionGate.java`, and offline dashboard |
| [Grafana Monitoring](docs/grafana-monitoring.md) | Provisioned Golden-Signals & SLO burn dashboards + PromQL alerts |
| [Cloud Deployment (AWS/GCP Free Tier)](docs/cloud-deployment.md) | Multi-cloud Terraform IaC user choice, deploy scripts, and teardown guide |
| [Virtual Threads Benchmark](docs/benchmarks/virtual-threads-benchmark.md) | Real measured Java 21 p50/p95/p99 latency & HikariCP contention analysis |
| [Kubernetes Helm & Istio](deploy/helm/nexuspay/README.md) | 10-service umbrella chart, HPA/PDB, `STRICT` mTLS & 90/10 canary split |
| [Container Builds](docker/dockerfiles/README.md) | Shared non-root multi-stage Java 21 Dockerfile |
| [Official References](docs/references.md) | Spring Boot 4, Cloud 2026, AI, gRPC, Debezium, Istio, DDIA & RFC links |

## Contributing, Governance & License

See [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [SECURITY.md](SECURITY.md), and [CHANGELOG.md](CHANGELOG.md). Released under the [MIT License](LICENSE).
