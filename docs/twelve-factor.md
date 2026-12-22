# Twelve-Factor App Compliance Audit

An honest, evidence-backed audit of NexusPay against all **12 factors** of [The Twelve-Factor App](https://12factor.net/). Every status reflects the actual repository state, including deliberate local-development compromises and production caveats.

## Summary Matrix

| # | Factor | Status | Primary Evidence |
| :-: | :--- | :--- | :--- |
| **I** | [Codebase](#i-codebase) | **Followed** | Single Maven multi-module repo, Git tags `v0.1.0`–`v2.0.0`, Helm `values-{dev,prod}.yaml` |
| **II** | [Dependencies](#ii-dependencies) | **Followed** | `pom.xml` BOMs, Maven Wrapper (`mvnw`, `mvnw.cmd`), `docker/dockerfiles/service.Dockerfile` |
| **III** | [Config](#iii-config) | **Partial** | `config-server/`, `config-repo/*.yml`, Vault KV v2 profile *(dev defaults exist)* |
| **IV** | [Backing Services](#iv-backing-services) | **Followed** | `docker-compose.yml`, env-driven JDBC/Redis/Kafka/LDAP/Vault URLs, Helm `ConfigMap` |
| **V** | [Build, Release, Run](#v-build-release-run) | **Partial** | Multi-stage `service.Dockerfile`, `.github/workflows/ci.yml` *(no automated CD push yet)* |
| **VI** | [Processes](#vi-processes) | **Followed** | RS256 JWT auth, Redis rate limiting & cache-aside, Postgres-backed outbox/sagas |
| **VII** | [Port Binding](#vii-port-binding) | **Followed** | Embedded HTTP servers (`8080`–`8086`, `8761`, `8888`, `9000`) + gRPC (`9091`) |
| **VIII** | [Concurrency](#viii-concurrency) | **Followed** | Java 21 virtual threads, stateless pods, Helm HPA (`autoscaling/v2`), Kafka consumer groups |
| **IX** | [Disposability](#ix-disposability) | **Partial** | Graceful shutdown (`30s`) + K8s probes in `config-repo/application.yml` & Helm *(bootstrap servers excluded)* |
| **X** | [Dev/Prod Parity](#x-devprod-parity) | **Followed** | Replicated Postgres/Redis, Kafka KRaft, Vault, OpenLDAP, Testcontainers `2.0.5` ITs |
| **XI** | [Logs](#xi-logs) | **Partial** | `logging.structured.format.console: logstash` + OTel/Prometheus *(bootstrap servers plain)* |
| **XII** | [Admin Processes](#xii-admin-processes) | **Partial** | Flyway `V1`/`V2` migrations, Spring Batch jobs, `scripts/*.sh` *(migrations run at boot)* |

---

## I. Codebase
- **Status**: **Followed**
- **Evidence**: One Git repository (`neolia-monu/spring-boot-tech`) tracks all Maven modules (`common-lib`, `grpc-contracts`, and 10 runnable services), `config-repo/`, `docker/`, `deploy/helm/nexuspay/`, `perf/`, and `docs/`. Environment differences are parameterized solely via `values-dev.yaml`, `values-prod.yaml`, Spring profiles (`native`, `vault`, `cdc`, `chaos-monkey`), and environment variables.
- **Verify**: `git tag -l` and `git status`

## II. Dependencies
- **Status**: **Followed**
- **Evidence**: Root [`pom.xml`](../pom.xml) declares explicit versions via `spring-boot-starter-parent:4.2.1`, `spring-cloud-dependencies:2026.0.1`, and managed test/runtime starters. The Maven Wrapper ([`mvnw`](../mvnw), [`mvnw.cmd`](../mvnw.cmd), `.mvn/wrapper/maven-wrapper.properties`) pins Maven `3.9.9` without requiring global installation. Containers build from isolated sources using [`docker/dockerfiles/service.Dockerfile`](../docker/dockerfiles/service.Dockerfile) (`maven:3.9.9-eclipse-temurin-21-alpine` -> `eclipse-temurin:21-jre-alpine`).
- **Verify**: `./mvnw -B dependency:tree -DoutputType=text`

## III. Config
- **Status**: **Partial (dev defaults caveat)**
- **Evidence**: [`config-server/src/main/resources/application.yml`](../config-server/src/main/resources/application.yml) serves environment-overridable configs from `config-repo/` (`native` profile) and HashiCorp Vault KV v2 (`vault` profile). Kubernetes deploys non-secret config via [`deploy/helm/nexuspay/templates/configmap.yaml`](../deploy/helm/nexuspay/templates/configmap.yaml) and secrets via `existingSecretName` (`nexuspay-secrets`).
- **Honest Caveat**: Local fallback defaults such as `POSTGRES_PASSWORD:nexuspay`, `LDAP_ADMIN_PASSWORD:admin`, and `VAULT_DEV_ROOT_TOKEN_ID: nexuspay-dev-token` are present in `config-repo/*.yml` and `docker-compose.yml` for one-command developer onboarding. Production deployments **must** override all credentials via Vault or Kubernetes `Secret`s and disable Vault dev mode.
- **Verify**: `helm template nexuspay deploy/helm/nexuspay -f deploy/helm/nexuspay/values-prod.yaml`

## IV. Backing Services
- **Status**: **Followed**
- **Evidence**: PostgreSQL primary/replica, Redis master/replica, Apache Kafka (KRaft), OpenLDAP, HashiCorp Vault, Consul, Debezium Connect, and OTel/Jaeger/Prometheus/Grafana are treated as attached resources referenced purely by URL/host env vars (`POSTGRES_PRIMARY_HOST`, `REDIS_MASTER_HOST`, `KAFKA_BOOTSTRAP_SERVERS`, `LDAP_URL`, `VAULT_ADDR`, `CONSUL_HOST`, `OTEL_EXPORTER_OTLP_ENDPOINT`). Swapping local Docker Compose containers for managed cloud services requires zero code changes.
- **Verify**: `docker compose config --quiet` and `docker compose --profile cdc config --quiet`

## V. Build, Release, Run
- **Status**: **Partial (no live registry push/CD pipeline)**
- **Evidence**: [`docker/dockerfiles/service.Dockerfile`](../docker/dockerfiles/service.Dockerfile) cleanly separates the Maven build stage from the minimal non-root JRE runtime stage (`appuser:10001`). [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs `release-packaging` on `v*` tags, building fat JARs, uploading artifacts, and smoke-building container images.
- **Honest Caveat**: Tag-based image publication to GHCR and automated Helm rollout (CD) are not yet wired; operators build and push images with immutable tags matching `global.imageTag`.
- **Verify**: Inspect `.github/workflows/ci.yml` (`release-packaging` job)

## VI. Processes
- **Status**: **Followed**
- **Evidence**: Services are stateless share-nothing JVM processes. Authentication uses stateless RS256 JWTs issued by `auth-service` (`9000`); rate-limiting counters live in Redis (`api-gateway`); read-model caching lives in Redis (`account-query-service`); outbox events, idempotency keys, and saga state persist in PostgreSQL (`ledger-service`, `fraud-scoring-service`, `saga-orchestrator-service`). No HTTP session stickiness or local-disk state is used.
- **Verify**: Check `deploy/helm/nexuspay/values-prod.yaml` (multi-replica `Deployment`s with no `PersistentVolumeClaim`s)

## VII. Port Binding
- **Status**: **Followed**
- **Evidence**: Every service embeds its own server and binds directly to a configurable port via `SERVER_PORT`: `config-server` (`8888`), `discovery-server` (`8761`), `auth-service` (`9000`), `api-gateway` (`8080`), `ledger-service` (`8081` HTTP + `9091` gRPC), `account-query-service` (`8082`), `settlement-batch-service` (`8083`), `graphql-gateway` (`8084`), `fraud-scoring-service` (`8085`), `saga-orchestrator-service` (`8086`).
- **Verify**: `deploy/helm/nexuspay/values.yaml` and `config-repo/*.yml`

## VIII. Concurrency
- **Status**: **Followed**
- **Evidence**: Request concurrency uses Java 21 virtual threads (`spring.threads.virtual.enabled: true` in [`config-repo/application.yml`](../config-repo/application.yml)), benchmarked in [`docs/benchmarks/virtual-threads-benchmark.md`](benchmarks/virtual-threads-benchmark.md). Horizontal scaling is handled via stateless Kubernetes replicas, [`hpa.yaml`](../deploy/helm/nexuspay/templates/hpa.yaml) (`autoscaling/v2`), Kafka consumer groups, and Debezium single-slot WAL streaming (`OUTBOX_MODE=cdc`).
- **Verify**: `java perf/VirtualThreadsBench.java`

## IX. Disposability
- **Status**: **Partial (bootstrap servers lack shared `config-repo/application.yml`)**
- **Evidence**: [`config-repo/application.yml`](../config-repo/application.yml) enables `server.shutdown: graceful` and `spring.lifecycle.timeout-per-shutdown-phase: 30s`, paired with `terminationGracePeriodSeconds: 30` and Actuator `startupProbe` / `readinessProbe` / `livenessProbe` in [`deploy/helm/nexuspay/templates/deployment.yaml`](../deploy/helm/nexuspay/templates/deployment.yaml). Runtime containers use `exec java` so `SIGTERM` reaches the JVM directly (PID 1).
- **Honest Caveat**: Bootstrap services (`config-server` and `discovery-server`) do not import `config-repo/application.yml`, so graceful shutdown and probe flags rely on the Helm `ConfigMap` env overrides (`SERVER_SHUTDOWN=graceful`, `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED=true`) when running in Kubernetes, rather than their local `application.yml` files alone.
- **Verify**: `config-repo/application.yml` and `deploy/helm/nexuspay/templates/configmap.yaml`

## X. Dev/Prod Parity
- **Status**: **Followed**
- **Evidence**: Local development uses the same backing engines as production—PostgreSQL 16 (primary + streaming replica with `wal_level=logical`), Redis 7 (master + replica), Apache Kafka 3.9.0 (KRaft), HashiCorp Vault 1.18, OpenLDAP 1.5.0, Debezium 2.7.3—and integration tests run against real containers via Testcontainers `2.0.5` rather than H2/embedded substitutes.
- **Verify**: `docker-compose.yml` and [`docs/testing.md`](testing.md)

## XI. Logs
- **Status**: **Partial (bootstrap servers use default pattern)**
- **Evidence**: [`config-repo/application.yml`](../config-repo/application.yml) configures Spring Boot's native structured JSON console logging (`logging.structured.format.console: logstash`) outputting event streams to `stdout` with correlated `traceId`, `spanId`, and `correlationId` MDC fields—no log files or local rotation agents. Metrics and traces stream out-of-process via `/actuator/prometheus` and OTLP (`4318`).
- **Honest Caveat**: `config-server` and `discovery-server` do not consume `config-repo/application.yml`; in Kubernetes they inherit `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash` from the shared `ConfigMap`.
- **Verify**: Inspect `config-repo/application.yml` and `deploy/helm/nexuspay/templates/configmap.yaml`

## XII. Admin Processes
- **Status**: **Partial (schema migrations execute at app startup)**
- **Evidence**: Schema evolution is versioned with Flyway (`ledger-service/src/main/resources/db/migration/V1__init_ledger_schema.sql`, `V2__enable_cdc_outbox_publication.sql`, `account-query-service/.../V1__init_account_query_schema.sql`, `settlement-batch-service/.../V1__init_settlement_schema.sql`). One-off operational tasks live in [`scripts/`](../scripts/) (`chaos-demo.sh`/`.ps1`, `setup-github-project.sh`/`.ps1`, `dev-up.sh`, `dev-down.sh`) and `settlement-batch-service` exposes Spring Batch reconciliation jobs on demand (`spring.batch.job.enabled: false`).
- **Honest Caveat**: Flyway runs automatically during service startup (`spring.flyway.enabled: true`). High-replica production clusters should consider extracting migrations into a dedicated Helm pre-upgrade `Job` to avoid concurrent lock contention during rollouts.
- **Verify**: List migrations via `find . -path "*/db/migration/*.sql"` (Unix) or `Get-ChildItem -Recurse -Filter "V*.sql"` (PowerShell)
