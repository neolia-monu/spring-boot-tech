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

## 2. Full 13-Module Test Matrix (`v2.3.0` Verified: **135/135 Passed — 119 Unit + 16 IT**)

| Module | Unit Tests (`*Test.java`) | Integration Tests (`*IT.java` — Testcontainers `2.0.5` / HTTP) | Count | Backing Containers Used |
| :--- | :--- | :--- | :---: | :--- |
| `common-lib` | API constants, RFC 7807 `ApiProblemFactory`, `OutboxEvent` & idempotency contracts | — | **9 unit** | — |
| `grpc-contracts` | Protobuf codegen (`protoc:4.36.2`, 13 messages) & `LedgerGrpcServiceGrpc` compilation | — | **compiled** | — *(added in `v1.2.0`)* |
| `config-server` | Context & profile loading | `VaultConfigIntegrationIT` | **3 unit + 1 IT** | `hashicorp/vault:1.18` |
| `discovery-server` | Eureka server config & smoke checks | — | **2 unit** | — |
| `auth-service` | `RsaKeyProviderTest`, `TokenServiceTest`, `AuthControllerTest` | `AuthServiceOpenLdapIT` | **9 unit + 3 IT** | `osixia/openldap:1.5.0` |
| `api-gateway` | `CorrelationAndVersionFilterTest`, `GatewaySecurityAndFallbackTest` | `RedisRateLimiterIT` | **8 unit + 1 IT** | `redis:7-alpine` |
| `ledger-service` | `LedgerControllerTest`, `LedgerServiceUnitTest`, `OutboxRelayPublisherTest`, `OutboxModeConfigurationTest`, `DebeziumConnectorConfigTest`, `LedgerGrpcServerTest` | `LedgerServiceIntegrationIT`, `DebeziumOutboxCdcIT` | **22 unit + 3 IT** | `postgres:16-alpine`, `apache/kafka:3.9.0`, `quay.io/debezium/connect:2.7.3.Final` |
| `account-query-service` | `AccountQueryControllerTest`, `AccountProjectionServiceTest`, `AccountQueryServiceTest`, `LedgerGrpcClientTest`, `GrpcTransportSmokeTest` | `AccountQueryServiceIntegrationIT` | **17 unit + 1 IT** | `postgres:16-alpine`, `redis:7-alpine`, `apache/kafka:3.9.0` |
| `settlement-batch-service` | `SettlementItemProcessorTest` | `DailySettlementJobIT`, `ChaosResilienceIntegrationIT` | **7 unit + 4 IT** | `postgres:16-alpine` + Chaos Monkey `4.0.0` |
| `graphql-gateway` | `GraphQlFederationTest`, `GraphQlSecurityAndLimitsTest`, `GraphQlResilienceTest` | — | **12 unit** | — *(added in `v1.3.0`)* |
| `fraud-scoring-service` | `DeterministicFraudRuleEngineTest`, `AiAnomalyEvaluatorTest`, `FraudScoringServiceTest` | `FraudScoringServiceIntegrationIT` | **11 unit + 1 IT** | `postgres:16-alpine`, `apache/kafka:3.9.0` *(added in `v1.4.0`)* |
| `saga-orchestrator-service` | `CrossBorderSagaOrchestratorTest` | `SagaOrchestratorServiceIntegrationIT` | **5 unit + 1 IT** | `postgres:16-alpine`, `apache/kafka:3.9.0` *(added in `v1.4.0`)* |
| `status-monitor-service` | `HealthStatusAggregatorTest`, `InternalStatusControllerTest`, `InternalSecurityTest` | `StatusMonitorIntegrationIT` | **14 unit + 1 IT** | Embedded JDK `HttpServer` targets *(added in `v2.1.0`)* |
| **Total** | **119 unit tests** | **16 integration tests** | **135 / 135** | **0 failed, 0 errors, 0 skipped** |

## 3. Spring Boot 4 & Testcontainers 2 Conventions

- Use **Jackson 3** packages: `tools.jackson.databind.*` (annotations remain in `com.fasterxml.jackson.annotation.*`).
- Use **`@MockitoBean` / `@MockitoSpyBean`** from `org.springframework.test.context.bean.override.mockito`.
- Use **Testcontainers `2.0.5`** renamed artifact IDs (`testcontainers-postgresql`, `testcontainers-kafka`, `testcontainers-junit-jupiter`, `spring-boot-testcontainers`).
- For Kafka `3.9.0` KRaft containers in custom ITs, ensure controller listener configuration matches `KAFKA_CONTROLLER_LISTENER_NAMES`.

## 4. Chaos & Load Testing

- **Runtime Fault Injection**: Start services with `--spring.profiles.active=chaos-monkey`, then drive assaults via `./scripts/chaos-demo.sh` (Linux/macOS) or `.\scripts\chaos-demo.ps1` (Windows).
- **Virtual Threads Benchmark**: Run `java perf/VirtualThreadsBench.java` (zero dependencies) or `./perf/run-benchmark.sh` with `RUN_K6=true` against a live stack. See [`docs/benchmarks/virtual-threads-benchmark.md`](benchmarks/virtual-threads-benchmark.md).
