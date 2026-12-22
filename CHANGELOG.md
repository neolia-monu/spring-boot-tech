# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Future Roadmap
- See open issues under the `Future Roadmap` milestone (Multi-Region Active-Active Replication & DR Drills, OpenTelemetry eBPF Profiling & Chaos Mesh, AsyncAPI Event Catalog & Consumer-Driven Contract Testing).

## [2.3.0] - 2026-12-22

### Added
- **Multi-Cloud Free-Tier Terraform IaC (`deploy/terraform/`, Closes #29)**:
  - Root Terraform configuration (`deploy/terraform/{main,variables,outputs,versions}.tf`) letting users choose `aws` or `gcp`, plus standalone entrypoints (`deploy/terraform/aws/`, `deploy/terraform/gcp/`) and reusable free-tier modules (`modules/aws-free-tier/`, `modules/gcp-free-tier/`) with bootstrap templates.
  - Hardened network ingress: zero `0.0.0.0/0` exposure on internal ports (`8095`, `3000`, `5432`) — restricted to VPC/subnet and SSH/IAP tunneling.
  - Cross-platform deployment scripts `scripts/deploy-cloud.sh` (LF, `100755`) and `scripts/deploy-cloud.ps1`, plus `Makefile` targets and [docs/cloud-deployment.md](docs/cloud-deployment.md).
  - Updated `deploy/helm/nexuspay/values.yaml` (`status-monitor-service` port `8095`, `internalOnly: true`, `ClusterIP`) and `.github/workflows/ci.yml` (`terraform-validate` job wired into `release-packaging`).
  - Added [ADR-010](docs/adr/ADR-010-multicloud-free-tier-and-internal-status-monitor.md).
- **Release Docs & Test Matrix**: Updated [docs/testing.md](docs/testing.md) (`135/135` 13-module matrix), [docs/architecture.md](docs/architecture.md) (13 modules + `ADR-010`), [docs/references.md](docs/references.md) (Terraform, AWS Free Tier, GCP Always Free), and `README.md`.

### Verified
- **Full 13-Module Maven Reactor (`.\mvnw.cmd -B verify`)**: **135/135 passed, 0 failed, 0 errors, 0 skipped** (**119 unit + 16 integration tests**, 14/14 reactor projects `BUILD SUCCESS`, `06:57 min`).
- **Spring Boot 4.2.1 Compliance**: `228` Java files scanned — `0` `@MockBean`/`@SpyBean`, `0` `com.fasterxml.jackson.databind` imports.
- **Terraform (`hashicorp/terraform:1.10`)**: `fmt -check -recursive` exit `0`; `init -backend=false` + `validate` **PASS** on root, standalone `aws`, and standalone `gcp`.
- **Docker Compose & RegressionGate**: `docker-compose config --quiet` (default + `--profile cdc`) exit `0`; `RegressionGate.java` exit `0` (PASS) / exit `1` (BREACH); `bash -n scripts/deploy-cloud.sh` and PowerShell AST parse clean; SnakeYAML `2.7` valid for `values.yaml` and `ci.yml`.

## [2.2.0] - 2026-12-22

### Added
- **Tech-Agnostic Performance, Load, Stress & Regression Testing Suite (`perf/`, Closes #27)**:
  - **Normalized Schema (`perf/schema/perf-result.schema.json`)**: JSON Schema (draft 2020-12) covering `load`, `stress`, `soak`, `spike`, and `regression` runs usable from k6, JMeter, Gatling, Locust, Vegeta, Java, Go, Python, or Node.
  - **k6 Suites**: `perf/k6/{load-test,stress-test,regression-gate}.js` configurable via env vars with `handleSummary()` emitting schema-compliant JSON.
  - **Zero-Dependency `perf/RegressionGate.java`**: Single-file Java 21 CLI (`java perf/RegressionGate.java <baseline.json> <candidate.json>`) printing ASCII regression tables, optional `--out` diff JSON, exiting `0` on PASS and `1` on BREACH.
  - **Sample Runs & Offline Bundle**: `perf/results/{baseline,candidate,candidate-regression,stress-run}.json` plus `sample-runs-bundle.js` for zero-CORS `file://` dashboard viewing.
  - **Interactive Dark-Mode Performance Dashboard (`perf/dashboard/{index.html,styles.css,app.js}`)**: 100% offline-safe (zero external CDN URLs) with Overview, Load Testing, Stress & Breakpoint, Regression Diff, and Import JSON tabs, plus [docs/performance-testing.md](docs/performance-testing.md).
- **Full-Fleet Prometheus Scraping & Provisioned Grafana Suite (`docker/`, Closes #28)**:
  - Updated `docker/prometheus/prometheus.yml` to scrape all **11 runnable services** (including `status-monitor-service:8095`) with explicit `service` and `tier` labels.
  - Added `docker/grafana/provisioning/dashboards/dashboards.yml` and mounted provisioning/dashboard directories in `docker-compose.yml`.
  - Provisioned 2 Grafana dashboards (`schemaVersion: 39`, `$datasource`/`$tier`/`$service` variables): `nexuspay-platform-overview.json` (22 panels — Golden Signals RED/USE, Service Status Matrix, Resilience4j, Chaos, Fraud, Sagas) and `nexuspay-performance-regression.json` (13 panels — SLO burn, latency, HikariCP saturation, 429s, Kafka lag, Redis cache hit ratio, health check latency).
  - Added usage guide [docs/grafana-monitoring.md](docs/grafana-monitoring.md).

### Verified
- `java perf/RegressionGate.java perf/results/baseline.json perf/results/candidate.json` **PASS** (exit `0`, p95 `-4.74%`, p99 `-6.24%`, RPS `+5.59%`, err `0.18%`); `candidate-regression.json` **BREACH** (exit `1`, p95 `+64.30%`, p99 `+118.11%`, RPS `-23.97%`, err `2.84%`).
- All 7 JSON files & both YAML files parse cleanly (LF only); `node --check` passes for `app.js` & `sample-runs-bundle.js`; `docker-compose config --quiet` (default + `--profile cdc`) exit `0`; zero external CDN URLs in `perf/dashboard/*`.

## [2.1.0] - 2026-12-22

### Added
- **Internal Health & Status Monitoring Service (`status-monitor-service:8095`, Closes #26)**:
  - New 13th Spring Boot `4.2.1` Maven module (`status-monitor-service/`) + `config-repo/status-monitor-service.yml`, using Jackson 3 (`tools.jackson.databind`), paired `-test` starters, and 12-Factor defaults (`server.shutdown: graceful`, `30s`, `spring.threads.virtual.enabled: true`, `logstash`).
  - **Internal-Only Access Control**: Not routed through `api-gateway`; protects `/`, static assets, and `/internal/api/**` behind `ROLE_INTERNAL_OPS` (Basic auth `ops` / `INTERNAL_OPS_PASSWORD` or `X-Internal-Monitor-Key` / `INTERNAL_MONITOR_API_KEY`), permits `/actuator/health` & `/actuator/prometheus` for cluster scraping, and injects `X-Robots-Tag: noindex, nofollow` and `X-Internal-Service: true` headers.
  - **Concurrent Virtual-Thread Poller (`ServiceHealthPoller`) & Aggregator (`HealthStatusAggregator`)**: Concurrently polls all 10 NexusPay services across `Edge`, `Core Domain`, `AI & Orchestration`, and `Platform Infra` tiers using Java 21 virtual threads, computing overall status (`OPERATIONAL` | `DEGRADED` | `PARTIAL_OUTAGE` | `MAJOR_OUTAGE`), exact counts, uptime %, rolling 60-tick heartbeat history, avg/p95 latencies, sub-component chips, and a 200-entry state-transition Incident Log.
  - **REST API & Prometheus Gauges**: Exposes `/internal/api/v1/status/{summary,services,services/{serviceId},poll,incidents}` and exports `nexuspay_service_up`, `nexuspay_service_health_latency_ms`, and `nexuspay_platform_services_{total,up,degraded,down}` gauges.
  - **Offline Dark-Mode SRE Dashboard UI** (`src/main/resources/static/{index.html,styles.css,app.js}`): 100% air-gapped safe (zero external CDN URLs), with `INTERNAL OPS ONLY` badge, 5 KPI cards, tier-grouped service cards with 60-tick uptime bars, filters/search, manual `"Poll Now"` + auto-refresh, and live incident timeline.

### Verified
- `.\mvnw.cmd -B -pl common-lib,status-monitor-service verify`: **24/24 passed, 0 failed, 0 errors, 0 skipped** (`common-lib`: 9 unit; `status-monitor-service`: 14 unit across `InternalStatusControllerTest`, `InternalSecurityTest`, `HealthStatusAggregatorTest` + 1 real `StatusMonitorIntegrationIT`).
- TDD verified: `707cb98 test(...)` precedes `a77ad07 feat(...)`; zero `@MockBean`/`@SpyBean`, zero `com.fasterxml.jackson.databind`, zero external URLs in static UI.

## [2.0.0] - 2026-12-22

### Added
- **Cross-Platform Unix/macOS & Windows DX**: Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`), LF Bash 3.2-safe scripts (`scripts/{chaos-demo,setup-github-project,dev-up,dev-down}.sh`, `perf/run-benchmark.sh`), root `Makefile`, `.gitattributes` LF rules, and CI checks (`./mvnw -B verify`, `docker compose` default + `cdc`, `bash -n`, `azure/setup-helm@v4` lint/template).
- **Comprehensive GitHub Issue Templates**: 6 structured YAML forms (`config.yml`, `feature-request.yml`, `adr-proposal.yml`, `chore-infra.yml`, updated `bug-report.yml` & `user-story.yml`) plus updated `PULL_REQUEST_TEMPLATE.md`.
- **12-Factor Compliance Audit & Open-Source Documentation**: [docs/twelve-factor.md](docs/twelve-factor.md) (honest I–XII audit with file evidence), [docs/ddia-and-cap.md](docs/ddia-and-cap.md), [docs/testing.md](docs/testing.md) (verified 120/120 12-module matrix), [docs/references.md](docs/references.md), updated [docs/architecture.md](docs/architecture.md), and minimized open-source `README.md` (74 lines).
- **Global Platform Config**: Updated `config-repo/application.yml` with `server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: 30s`, and `logging.structured.format.console: logstash`.

### Verified
- **Full 12-Module Maven Reactor (`.\mvnw.cmd -B verify`)**: **120/120 passed, 0 failed, 0 errors, 0 skipped** (**105 unit + 15 real Testcontainers `2.0.5` ITs**, 13/13 reactor projects `SUCCESS`, 4m47s).
  - `common-lib`: 9 unit · `grpc-contracts`: compiled (13 `protoc` messages + `LedgerGrpcServiceGrpc`) · `config-server`: 3 unit + 1 IT · `discovery-server`: 2 unit · `auth-service`: 9 unit + 3 IT · `api-gateway`: 8 unit + 1 IT · `ledger-service`: 22 unit + 3 IT · `account-query-service`: 17 unit + 1 IT · `settlement-batch-service`: 7 unit + 4 IT · `graphql-gateway`: 12 unit · `fraud-scoring-service`: 11 unit + 1 IT · `saga-orchestrator-service`: 5 unit + 1 IT.
- Zero forbidden Boot 4 patterns across 218 `.java`/`.xml` files (0 `@MockBean`/`@SpyBean`, 0 `com.fasterxml.jackson.databind`, 0 legacy Testcontainers artifacts).
- `docker-compose config --quiet` (default + `--profile cdc`) and `bash -n` across all 7 shell scripts exit `0`.

## [1.5.0] - 2026-12-22

### Added
- **Kubernetes Helm Umbrella Chart & Istio Service Mesh (`deploy/helm/nexuspay/`, Closes #18)**:
  - Parameterized `Chart.yaml`, `values.yaml`, `values-dev.yaml`, `values-prod.yaml`, and templates (`deployment.yaml`, `service.yaml`, `hpa.yaml`, `pdb.yaml`, `configmap.yaml`, `serviceaccount.yaml`) covering all 10 runnable services plus `ledger-service` gRPC `:9091`, with non-root security context (`10001`), startup/readiness/liveness probes, and `terminationGracePeriodSeconds: 30`.
  - Istio traffic & security manifests (`Gateway`, `VirtualService` with 90/10 canary split + retries/timeouts, `DestinationRule` with `ISTIO_MUTUAL` + `outlierDetection`, `PeerAuthentication` `STRICT`).
- **Java 21 Virtual Threads Load Benchmark (`perf/`, Closes #20)**:
  - Added single-file `perf/VirtualThreadsBench.java`, `perf/k6/ledger-and-query-benchmark.js`, `perf/run-benchmark.{sh,ps1}`, and measured report [docs/benchmarks/virtual-threads-benchmark.md](docs/benchmarks/virtual-threads-benchmark.md).
  - Measured on JDK 21.0.12.1 (Win 11, 28 cores): pure I/O 25ms (`10.7x–14.4x` throughput, p99 `-91%` to `-93%`), high-concurrency I/O 50ms (`36.0x–39.3x` throughput, p99 `-97%`), and HikariCP-bounded DB pool scenarios highlighting the need for bulkhead/pool backpressure.
- **Cross-Platform Unix/macOS DX & CI**: Added Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`), LF Bash 3.2-safe scripts (`scripts/{chaos-demo,setup-github-project,dev-up,dev-down}.sh`), root `Makefile`, `.gitattributes` LF rules, and updated `.github/workflows/ci.yml` (`./mvnw -B verify`, compose validation, `bash -n`, `azure/setup-helm@v4` lint/template).
- **Issue Templates & 12-Factor / Open-Source Docs**: Added `config.yml`, `feature-request.yml`, `adr-proposal.yml`, `chore-infra.yml`, updated `bug-report.yml`, `user-story.yml`, `PULL_REQUEST_TEMPLATE.md`, `config-repo/application.yml` (`graceful` shutdown `30s`, `logstash` logging), `docs/twelve-factor.md`, `docs/ddia-and-cap.md`, `docs/testing.md`, `docs/references.md`, updated `docs/architecture.md` (12 modules), and minimized root `README.md` (**74 lines**).

### Verified
- `bash -n` on all 6 shell scripts, LF-only check (0 CR bytes), SnakeYAML 2.7 parse (12/12 YAML files), `docker-compose config --quiet` (default + `--profile cdc`), `java perf/VirtualThreadsBench.java`, and local `README.md` link check (13/13 valid).

## [1.4.0] - 2026-12-22

### Added
- **Spring AI Real-Time Fraud Scoring Agent (`fraud-scoring-service:8085`, Closes #21)**:
  - AP Kafka sidecar consuming `ledger.events.v1` with PostgreSQL idempotency (`processed_fraud_events`) and Flyway `V1__init_fraud_schema.sql`.
  - Hybrid scoring combining deterministic rule engine (high-value, flagged keywords, round-trip/self-transfer, velocity spike) with Spring AI `2.1.1` `ChatClient` backed by an offline `HeuristicFraudChatModel` default (plus `application-openai.yml` profile for live LLM providers).
  - Wrapped AI evaluation in Resilience4j `@CircuitBreaker(name = "fraudAiModel", fallbackMethod = "evaluateFallback")` (propagating AI errors cleanly so repeated faults trip the breaker to `OPEN` and fall back deterministically).
  - Publishes alerts (`riskScore >= threshold`) to Kafka `fraud.alerts.v1` with `X-Correlation-Id` and `traceparent` headers; exposes REST API (`GET /api/v1/fraud/alerts`, `GET /api/v1/fraud/alerts/{id}`, `POST /api/v1/fraud/evaluate`) and Micrometer metrics (`nexuspay_fraud_alerts_total`, `nexuspay_fraud_score`).
- **Distributed Cross-Border Saga Orchestrator (`saga-orchestrator-service:8086`, Closes #22)**:
  - Durable PostgreSQL Saga State Machine (Flyway `V1__init_saga_schema.sql`: `cross_border_sagas`, `saga_step_logs`, `saga_idempotency_keys`).
  - Forward steps: `RESERVE_FX_QUOTE` → `DEBIT_SOURCE_LEDGER` → `CLEAR_EXTERNAL_RAIL` (protected by Boot 4 native `org.springframework.resilience.annotation.Retryable` + Resilience4j `@CircuitBreaker` + optional `application-chaos-monkey.yml` profile) → `COMPLETE_SETTLEMENT` emitting `SAGA_COMPLETED` to `saga.events.v1`.
  - Automatic reverse compensation on failure: `CANCEL_EXTERNAL_RAIL` → `REFUND_SOURCE_LEDGER` → `RELEASE_FX_QUOTE` → `COMPENSATED` emitting `SAGA_COMPENSATED` to `saga.events.v1`, propagating `X-Correlation-Id` and `traceparent`.
  - REST API: `POST /api/v1/sagas/cross-border`, `GET /api/v1/sagas/{id}`, `GET /api/v1/sagas`, `POST /api/v1/sagas/{id}/recover`.
- **Architecture Decision Record**: Added [ADR-009](docs/adr/ADR-009-spring-ai-fraud-and-saga-orchestration.md) documenting AP AI sidecar isolation and Saga Orchestration vs Choreography trade-offs.
- **Root Maven Build**: Added `spring-ai.version=2.1.1` and `org.springframework.ai:spring-ai-bom` to root `pom.xml`.
- **Tests**: Added 16 unit tests + 2 real Testcontainers `2.0.5` ITs (`FraudScoringServiceIntegrationIT` and `SagaOrchestratorServiceIntegrationIT` with `postgres:16-alpine` + `apache/kafka:3.9.0`).

### Verified
- `mvn -B -pl common-lib,fraud-scoring-service,saga-orchestrator-service verify`: **27 passed, 0 failed, 0 errors, 0 skipped** (`common-lib`: 9; `fraud-scoring-service`: 11 unit + 1 IT; `saga-orchestrator-service`: 5 unit + 1 IT).
- Resilience4j CB hardening fix (`6823abd`) verified: `AiAnomalyEvaluator` propagates exceptions to trip `fraudAiModel` to `OPEN` and fall back deterministically.

## [1.3.0] - 2026-12-22

### Added
- **GraphQL Federation Gateway (`graphql-gateway:8084`, Closes #19)**: New Apollo Federation v2 subgraph module (`federation-graphql-java-support:7.1.1` aligned with Boot `4.2.1` / `graphql-java:26.2`) exposing federated entities (`Account`, `Transfer`, `SettlementBatch`, `PlatformOverview`) with `@key` directives, `_entities` resolver, and `_service { sdl }`.
- **Query Guardrails**: Configured `MaxQueryDepthInstrumentation(6)` and `MaxQueryComplexityInstrumentation(50)` blocking abusive or deeply nested queries.
- **Resilience & Security**: Wrapped downstream `RestClient` adapters (`AccountQueryClient`, `LedgerClient`, `SettlementClient`) in Resilience4j `@CircuitBreaker` with graceful degraded fallbacks, plus OAuth2 JWT Resource Server enforcement toggled via `nexuspay.graphql.security.enabled` (default `true`).
- **Config & Operations**: Added `config-repo/graphql-gateway.yml`, `server.shutdown: graceful` (`30s`), and structured JSON (`logstash`) console logging.
- **Tests**: Added `GraphQlFederationTest` (6), `GraphQlResilienceTest` (2), and `GraphQlSecurityAndLimitsTest` (4).

### Verified
- `mvn -B -pl common-lib,graphql-gateway verify`: **21 passed, 0 failed, 0 errors, 0 skipped** (`common-lib`: 9; `graphql-gateway`: 12).

## [1.2.0] - 2026-12-22

### Added
- **Shared gRPC Contract Module (`grpc-contracts`, Closes #17)**: Added `src/main/proto/nexuspay/ledger/v1/ledger.proto` (`LedgerGrpcService` with `GetAccountBalance`, `GetTransferStatus`, `CheckSufficientFunds`) using decimal strings for exact financial amounts and ISO-8601 UTC strings for timestamps. Compiled with `protobuf-maven-plugin:5.1.13` / `protoc:4.36.2` plus wire-compatible `LedgerGrpcServiceGrpc.java` using standard `io.grpc` APIs.
- **Ledger gRPC Server (`ledger-service`)**: Added `LedgerGrpcServerService` (`spring.grpc.server.port`, default `9091`) and `GrpcCorrelationServerInterceptor` extracting `X-Correlation-Id` and `traceparent` metadata into SLF4J MDC (echoing correlation IDs and clearing MDC in `finally` blocks), with `NOT_FOUND` and `INVALID_ARGUMENT` gRPC status mappings.
- **Account Query gRPC Client (`account-query-service`)**: Added dual-mode transport toggle (`nexuspay.account-query.transport`, env `ACCOUNT_QUERY_TRANSPORT`, default `rest`), `LedgerGrpcClient` (`spring.grpc.client.channel.ledger.target`, default `static://localhost:9091`) wrapped in Resilience4j `@CircuitBreaker(name = "ledgerAuthoritative")` with stale cache/replica fallback, and `GrpcCorrelationClientInterceptor` propagating `X-Correlation-Id` and `traceparent`.
- **Architecture Decision Record**: Added [ADR-008](docs/adr/ADR-008-grpc-inter-service-transport.md) documenting gRPC/Protobuf vs REST/JSON trade-offs, edge vs internal boundaries, W3C/correlation propagation, and the Windows WDAC-compliant stub strategy.
- **Tests**: Added `LedgerGrpcServerTest` (6 unit), `LedgerGrpcClientTest` (5 unit), and `GrpcTransportSmokeTest` (2 unit — verifying `Protobuf=117 bytes vs JSON=209 bytes`, **44.0% smaller**).

### Verified
- `mvn -B -pl common-lib,grpc-contracts,ledger-service,account-query-service verify`: **52 passed, 0 failed, 0 errors, 0 skipped** (48 unit + 4 real Testcontainers 2.0.5 ITs).

## [1.1.0] - 2026-12-22

### Added
- **Dual-Mode Outbox Relay** (`ledger-service`, Closes #16): `OutboxRelayMode` (`POLLING` | `CDC`) and `OutboxProperties` (`nexuspay.ledger.outbox.mode`, env `OUTBOX_MODE`, default `polling`). `OutboxRelayPublisher` is gated by `@ConditionalOnProperty` so `cdc` mode disables polling while `LedgerService` continues writing `outbox_events` atomically.
- **`OutboxModeHealthIndicator`**: Exposes `/actuator/health` `outboxMode` details (`mode`, `topic`, `publicationName`, `pollingEnabled`).
- **Flyway Logical Publication**: Added `V2__enable_cdc_outbox_publication.sql` (`ALTER TABLE outbox_events REPLICA IDENTITY DEFAULT` + idempotent `CREATE PUBLICATION nexuspay_outbox_pub FOR TABLE outbox_events`).
- **Debezium Kafka Connect `cdc` Profile**: Updated `docker-compose.yml` (`postgres-primary` `wal_level=logical`, optional `debezium-connect` on `8085:8083`, `debezium-init`), added `docker/debezium/ledger-outbox-connector.json` (Debezium `PostgresConnector` + `EventRouter` SMT + `StringConverter` matching `LedgerEventsKafkaListener`), `docker/debezium/register-connector.sh`, and `.gitattributes` enforcing LF endings on `docker/debezium/*.sh`.
- **Architecture Decision Record**: Added [ADR-007](docs/adr/ADR-007-debezium-cdc-outbox-relay.md) comparing polling vs Debezium WAL CDC (including replication slot/WAL bloat trade-offs and Debezium 2.7.3 `TIMESTAMPTZ` compatibility note) and cross-linked from `ADR-004`.
- **Tests**: Added `OutboxModeConfigurationTest` (2 unit), `DebeziumConnectorConfigTest` (1 unit), and real Testcontainers `DebeziumOutboxCdcIT` (1 IT spanning `postgres:16-alpine`, `apache/kafka:3.9.0`, and `quay.io/debezium/connect:2.7.3.Final`).
- **Future Roadmap**: Added Issue #22 (`[Roadmap] Distributed Saga Orchestrator & Compensation Engine for Cross-Border Settlements`) and cleaned up control-character typos in Issues #19 and #20.

### Verified
- Full 8-module Maven reactor (`mvn -B verify`): **77 passed, 0 failed, 0 errors, 0 skipped** (64 unit + 13 real Testcontainers 2.0.5 ITs).
- `docker-compose config --quiet` and `docker-compose --profile cdc config --quiet`: both exit 0.

## [1.0.0] - 2026-12-22

### Added
- Production-ready GA documentation polish in `README.md` covering all 8 modules with verified ports (`api-gateway:8080`, `ledger-service:8081`, `account-query-service:8082`, `settlement-batch-service:8083`, `discovery-server:8761`, `config-server:8888`, `auth-service:9000`), verified test matrix, CAP/DDIA/12-Factor mapping, `scripts/chaos-demo.ps1`, multi-stage Docker build guide, GitHub releases/milestones/roadmap links, and GitHub Projects V2 setup instructions.

### Verified
- Full 8-module Maven reactor (`mvn -B verify`): **73 passed, 0 failed, 0 errors, 0 skipped** (61 unit + 12 real Testcontainers 2.0.5 ITs).
- `docker-compose config --quiet`: exit 0 (14 infrastructure services).
- Releases `v0.1.0`, `v0.2.0`, `v0.3.0`, `v0.4.0`, and `v1.0.0` published; issues #1–#15 closed; `Future Roadmap` issues #16–#21 open for community contributions.

## [0.4.0] - 2026-12-22

### Added
- `settlement-batch-service` (`8083`): Fault-tolerant Spring Batch 6 chunked daily settlement & reconciliation job (`dailySettlementJob`) with PostgreSQL + Flyway, skip/retry policies (`InvalidSettlementException` skipLimit 10, `TransientSettlementException` retryLimit 3), `SkipListener` / `JobExecutionListener` Micrometer metrics, REST API (`POST /api/v1/settlements/run`, `GET /api/v1/settlements/executions/{id}`, `GET /api/v1/settlements/batches`), and disabled-by-default nightly schedule.
- Chaos Monkey `4.0.0` (`chaos-monkey` profile) integrated with Resilience4j `@CircuitBreaker` (`clearingHouse`) and `scripts/chaos-demo.ps1` assault/observability helper.
- Shared optimized multi-stage Dockerfile (`docker/dockerfiles/service.Dockerfile`, Java 21 Alpine builder + non-root Temurin 21 JRE Alpine runtime, `HEALTHCHECK`, `-XX:MaxRAMPercentage=75.0`) and service guide (`docker/dockerfiles/README.md`).
- GitHub Actions CI workflow (`.github/workflows/ci.yml`) running `mvn -B verify` with JDK 21 Temurin + Maven cache and `docker-compose config --quiet`.

### Fixed & Verified
- Updated `docker/dockerfiles/service.Dockerfile` `org.opencontainers.image.source` label to `https://github.com/neolia-monu/spring-boot-tech`.
- Full 8-module reactor `mvn -B verify`: **73 passed, 0 failed, 0 errors, 0 skipped** (61 unit + 12 real Testcontainers 2.0.5 ITs).
- `docker-compose config --quiet`: exit 0.

## [0.3.0] - 2026-12-22

### Added
- `ledger-service` (`8081`, CP write model): Double-entry payment ledger backed by PostgreSQL Primary + Flyway, `@Version` optimistic locking (`409 Conflict` on exhaustion), `X-Idempotency-Key` replay/dedup, Transactional Outbox (`outbox_events`) + `OutboxRelayPublisher` to Kafka `ledger.events.v1`, Boot 4 native `@EnableResilientMethods`/`@Retryable`/`@ConcurrencyLimit`, Resilience4j `@CircuitBreaker`, Chaos Monkey `4.0.0` (`chaos-monkey` profile), OTel tracing, and structured JSON (`logstash`) logging.
- `account-query-service` (`8082`, AP/CQRS read model): PostgreSQL Read Replica projections + Flyway, idempotent Kafka consumer with DLQ (`ledger.events.v1.dlq`), Redis cache-aside with TTL and freshness metadata, LoadBalancer `RestClient` calling `ledger-service` wrapped in Resilience4j `@CircuitBreaker` + `@Bulkhead` falling back to stale cache (`CAP-Mode: AP-Fallback`), distributed tracing across HTTP & Kafka, structured JSON logging, and Chaos Monkey `4.0.0` (`chaos-monkey` profile).

### Fixed & Verified
- Updated `config-repo/account-query-service.yml` to target Redis master (`REDIS_MASTER_PORT:6379`) for cache-aside writes, with optional read-replica properties documented separately.
- `mvn -B -pl common-lib,ledger-service,account-query-service verify`: **35 passed, 0 failed, 0 errors, 0 skipped** (real Testcontainers 2.0.5 `postgres:16-alpine`, `redis:7-alpine`, and `apache/kafka:3.9.0` ITs).

## [0.2.0] - 2026-12-22

### Added
- `auth-service` (`9000`): OpenLDAP (`dc=nexuspay,dc=io`) backed OAuth2 RS256 JWT token issuer (`POST /api/v1/auth/token`, `GET /.well-known/jwks.json`, `GET /api/v1/auth/me`) with Vault-configurable signing keys (ephemeral dev fallback), Consul discovery, Actuator, and OpenTelemetry tracing.
- `api-gateway` (`8080`): Spring Cloud Gateway WebFlux edge router with Consul `lb://` routes, Redis reactive `RequestRateLimiter`, Resilience4j reactive Circuit Breaker returning RFC 7807 `503 Service Unavailable` fallbacks, OAuth2 JWT Resource Server validation, `X-API-Version: v1`, `X-Correlation-Id`, and W3C/B3 trace header propagation.

### Verified
- `mvn -B -pl common-lib,auth-service,api-gateway verify`: **30 passed, 0 failed, 0 errors, 0 skipped** (including real Testcontainers 2.0.5 `osixia/openldap:1.5.0` and `redis:7-alpine` ITs).
- Aligned `auth-service` port and issuer-uri to `9000` matching `config-repo/auth-service.yml` and Prometheus scrape targets.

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
