# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Planned
- `v0.2.0`: `auth-service` (OpenLDAP + OAuth2/JWT + Vault), `api-gateway` (Consul LB, Redis Rate Limit, Resilience4j CB, API versioning)
- `v0.3.0`: `ledger-service` (CP, optimistic locking, idempotency, transactional outbox), `account-query-service` (AP, read replica, Redis cache-aside, CQRS + DLQ), HTTP+Kafka tracing & JSON logging
- `v0.4.0`: `settlement-batch-service` (Spring Batch fault-tolerant reconciliation), Chaos Monkey 4.0.0 assaults, multi-stage Dockerfiles & GitHub Actions CI
- `v1.0.0`: Full-stack verification, documentation polish, and GA release

## [0.1.0] - 2026-12-22

### Added
- Open-source repository governance (`LICENSE`, `README.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, issue/PR templates, `scripts/setup-github-project.ps1`).
- Architecture documentation with Mermaid diagrams (`docs/architecture.md`) and ADRs `ADR-001` through `ADR-006`.
- Root Maven parent POM targeting **Java 21**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1 (Paddington)**, and **Chaos Monkey 4.0.0** property management.
- `common-lib`: API version constants (`/api/v1`), correlation & trace header constants (`X-Idempotency-Key`, `X-Correlation-Id`, W3C/B3), RFC 7807 `ApiProblemFactory`, domain exceptions, `OutboxEvent`, and `IdempotencyRecord` contracts (Jackson 3).
- `config-server`: Spring Cloud Config Server (`8888`) with native `config-repo/` for all NexusPay services, HashiCorp Vault KV v2 profile configuration, Actuator health/info/prometheus, and OpenTelemetry tracing.
- `discovery-server`: Netflix Eureka Server (`8761`) dual-registry reference alongside HashiCorp Consul, Actuator health/info/prometheus, and OpenTelemetry tracing.
- Replicated local `docker-compose.yml` stack: PostgreSQL 16 primary + streaming standby read replica, Redis 7 master + replica, Apache Kafka (KRaft) + Kafka UI, Consul, Vault (dev + KV v2 seed), OpenLDAP (`dc=nexuspay,dc=io` seed), OpenTelemetry Collector, Jaeger (Zipkin compat), Prometheus, and Grafana (provisioned datasource).

### Fixed & Verified
- Guarded `config-server` `vault` profile (`spring.cloud.vault.enabled: false`) to prevent a `vaultClient` `BeanDefinitionOverrideException` between `VaultAutoConfiguration` and Config Server's `SpringVaultClientConfiguration` on Spring Cloud 2026.0.1.
- Full reactor `mvn verify`: **15 passed, 0 failed, 0 errors, 0 skipped** (including real Testcontainers 2.0.5 `hashicorp/vault:1.18` IT).
- `docker-compose config --quiet` passed with 14 infrastructure services validated.
