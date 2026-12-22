# Testing Strategy & Module Verification Guide

NexusPay enforces **strict TDD** (`test(...)` commit before `feat(...)` commit), **Spring Boot 4.2.1** test annotations (`@MockitoBean` / `@MockitoSpyBean` — never removed `@MockBean` / `@SpyBean`), and real container verification via **Testcontainers `2.0.5`**.

## 1. Running Tests (Cross-Platform)

| Goal | Linux / macOS | Windows (PowerShell) |
| :--- | :--- | :--- |
| Full build + unit + Testcontainers ITs | `./mvnw -B verify` | `.\mvnw.cmd -B verify` |
| Unit tests only (fast, no Docker) | `./mvnw -B test` | `.\mvnw.cmd -B test` |
| Single module + upstream deps | `./mvnw -B -pl ledger-service -am verify` | `.\mvnw.cmd -B -pl ledger-service -am verify` |
| Compose validation (default + CDC) | `docker compose config --quiet && docker compose --profile cdc config --quiet` | `docker-compose config --quiet; docker-compose --profile cdc config --quiet` |
| Shell script syntax check | `bash -n scripts/*.sh perf/*.sh docker/debezium/*.sh` | `& "C:\Program Files\Git\bin\bash.exe" -n scripts/*.sh perf/*.sh` |
| Helm chart lint & template render | `make helm-lint` | `helm lint deploy/helm/nexuspay` |

> **Prerequisite for `*IT.java`**: Docker Desktop / Docker Engine must be running. Maven Failsafe runs `**/*IT.java` during `verify`; Surefire runs `**/*Test.java` and `**/*Tests.java` during `test`.

## 2. Full 12-Module Test Matrix

| Module | Unit Tests (`*Test.java`) | Integration Tests (`*IT.java` — Testcontainers `2.0.5`) | Backing Containers Used |
| :--- | :--- | :--- | :--- |
| `common-lib` | API constants, RFC 7807 `ApiProblemFactory`, `OutboxEvent` & idempotency contracts | — | — |
| `grpc-contracts` | Protobuf codegen & schema compilation | — | — *(added in `v1.2.0`)* |
| `config-server` | Context & profile loading | `VaultConfigIntegrationIT` | `hashicorp/vault:1.18` |
| `discovery-server` | Eureka server config & smoke checks | — | — |
| `auth-service` | `RsaKeyProviderTest`, `TokenServiceTest`, `AuthControllerTest` | `AuthServiceOpenLdapIT` | `osixia/openldap:1.5.0` |
| `api-gateway` | `CorrelationAndVersionFilterTest`, `GatewaySecurityAndFallbackTest` | `RedisRateLimiterIT` | `redis:7-alpine` |
| `ledger-service` | `LedgerControllerTest`, `LedgerServiceUnitTest`, `OutboxRelayPublisherTest`, `OutboxModeConfigurationTest`, `DebeziumConnectorConfigTest`, gRPC server tests (`v1.2.0`) | `LedgerServiceIntegrationIT`, `DebeziumOutboxCdcIT` | `postgres:16-alpine`, `apache/kafka:3.9.0`, `quay.io/debezium/connect:2.7.3.Final` |
| `account-query-service` | `AccountQueryControllerTest`, `AccountProjectionServiceTest`, `AccountQueryServiceTest`, gRPC client tests (`v1.2.0`) | `AccountQueryServiceIntegrationIT` | `postgres:16-alpine`, `redis:7-alpine`, `apache/kafka:3.9.0` |
| `settlement-batch-service` | `SettlementItemProcessorTest` | `DailySettlementJobIT`, `ChaosResilienceIntegrationIT` | `postgres:16-alpine` + Chaos Monkey `4.0.0` |
| `graphql-gateway` | `GraphQlFederationTest`, `GraphQlSecurityAndLimitsTest`, `GraphQlResilienceTest` | — | — *(added in `v1.3.0`)* |
| `fraud-scoring-service` | Rule engine, Spring AI `ChatClient` scoring, CB fallback | Fraud Kafka-to-Postgres-to-alert IT | `postgres:16-alpine`, `apache/kafka:3.9.0` *(added in `v1.4.0`)* |
| `saga-orchestrator-service` | Happy path, debit failure, external rail reverse compensation, idempotency replay | Saga durable step log & Kafka event IT | `postgres:16-alpine`, `apache/kafka:3.9.0` *(added in `v1.4.0`)* |

## 3. Spring Boot 4 & Testcontainers 2 Conventions

- Use **Jackson 3** packages: `tools.jackson.databind.*` (annotations remain in `com.fasterxml.jackson.annotation.*`).
- Use **`@MockitoBean` / `@MockitoSpyBean`** from `org.springframework.test.context.bean.override.mockito`.
- Use **Testcontainers `2.0.5`** renamed artifact IDs (`testcontainers-postgresql`, `testcontainers-kafka`, `testcontainers-junit-jupiter`, `spring-boot-testcontainers`).
- For Kafka `3.9.0` KRaft containers in custom ITs, ensure controller listener configuration matches `KAFKA_CONTROLLER_LISTENER_NAMES`.

## 4. Chaos & Load Testing

- **Runtime Fault Injection**: Start services with `--spring.profiles.active=chaos-monkey`, then drive assaults via `./scripts/chaos-demo.sh` (Linux/macOS) or `.\scripts\chaos-demo.ps1` (Windows).
- **Virtual Threads Benchmark**: Run `java perf/VirtualThreadsBench.java` (zero dependencies) or `./perf/run-benchmark.sh` with `RUN_K6=true` against a live stack. See [`docs/benchmarks/virtual-threads-benchmark.md`](benchmarks/virtual-threads-benchmark.md).
