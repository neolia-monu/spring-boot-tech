# Provisioned Grafana Dashboards & Prometheus Monitoring Guide

NexusPay ships with full-fleet Prometheus scraping across **all 11 runnable services** and two auto-provisioned Grafana dashboards (`schemaVersion: 39`).

## 1. Fleet Scrape Topology

[`docker/prometheus/prometheus.yml`](../docker/prometheus/prometheus.yml) scrapes `/actuator/prometheus` on every service with explicit `service` and `tier` labels:

| Tier | Service | Target |
| :--- | :--- | :--- |
| **Edge** | `api-gateway` | `host.docker.internal:8080` |
| **Edge** | `graphql-gateway` | `host.docker.internal:8084` |
| **Core Domain** | `ledger-service` | `host.docker.internal:8081` |
| **Core Domain** | `account-query-service` | `host.docker.internal:8082` |
| **Core Domain** | `settlement-batch-service` | `host.docker.internal:8083` |
| **AI & Orchestration** | `fraud-scoring-service` | `host.docker.internal:8085` |
| **AI & Orchestration** | `saga-orchestrator-service` | `host.docker.internal:8086` |
| **Platform Infra** | `config-server` | `host.docker.internal:8888` |
| **Platform Infra** | `discovery-server` | `host.docker.internal:8761` |
| **Platform Infra** | `auth-service` | `host.docker.internal:9000` |
| **Internal Ops** | `status-monitor-service` | `host.docker.internal:8095` |

## 2. Starting Grafana & Prometheus

```bash
docker compose up -d prometheus jaeger otel-collector grafana
```

| UI | URL | Credentials |
| :--- | :--- | :--- |
| **Grafana** | `http://localhost:3000` | `admin` / `admin` |
| **Prometheus** | `http://localhost:9090` | *(none)* |
| **Jaeger Tracing** | `http://localhost:16686` | *(none)* |

Dashboards are mounted read-only from `./docker/grafana/dashboards` via [`docker/grafana/provisioning/dashboards/dashboards.yml`](../docker/grafana/provisioning/dashboards/dashboards.yml) and automatically refresh every 10 seconds under the **NexusPay** folder.

## 3. Exploring the Two Provisioned Dashboards

Both dashboards include `$datasource`, `$tier`, and `$service` template variables (multi-select + `All` supported).

### 3.1 `NexusPay — Platform Overview & Golden Signals`
File: [`docker/grafana/dashboards/nexuspay-platform-overview.json`](../docker/grafana/dashboards/nexuspay-platform-overview.json)

- **Service Status Matrix**: `up` and `nexuspay_service_up` counts (`UP`, `DEGRADED`, `DOWN`) plus per-service status table.
- **RED Signals**: Total HTTP RPS, 5xx error rate %, and `p50 / p95 / p99` latency from `http_server_requests_seconds_bucket`.
- **USE Signals**: JVM heap used %, GC pause rate, live/virtual threads, and HikariCP active vs pending connections.
- **Resilience & Domain**: Resilience4j circuit breaker state (`resilience4j_circuitbreaker_state`), Chaos Monkey assaults, fraud alerts (`nexuspay_fraud_alerts_total`), and saga outcomes (`nexuspay_sagas_total`).

### 3.2 `NexusPay — Performance, Stress & SLO Burn`
File: [`docker/grafana/dashboards/nexuspay-performance-regression.json`](../docker/grafana/dashboards/nexuspay-performance-regression.json)

- **Throughput vs Latency SLO**: Overlay of RPS against `p95 < 200ms` and `p99 < 500ms` SLO threshold lines.
- **Error Budget Burn Rate**: Fast burn (`1h`) and medium burn (`6h`) relative to a `99.9%` availability SLO (`0.001` error budget).
- **Saturation & Protection**: HikariCP pool utilization % (`active / max`), pending connection acquisition queue, and API Gateway `429` rate limit hits.
- **Messaging, Cache & Fleet Health**: Kafka consumer lag / consumption rate, Redis cache hit ratio, per-service health probe latency (`nexuspay_service_health_latency_ms`), fraud score distribution (`nexuspay_fraud_score`), and settlement throughput (`nexuspay_settlement_items_settled_total`).

## 4. Recommended PromQL Alert Rules

```yaml
groups:
  - name: nexuspay-slo-alerts
    rules:
      - alert: NexusPayServiceDown
        expr: up{job="nexuspay-platform"} == 0
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "{{ $labels.service }} ({{ $labels.tier }}) is down"

      - alert: NexusPayHighErrorBudgetBurn
        expr: |
          (sum(rate(http_server_requests_seconds_count{job="nexuspay-platform",status=~"5.."}[1h]))
           / clamp_min(sum(rate(http_server_requests_seconds_count{job="nexuspay-platform"}[1h])), 1))
          / 0.001 > 14.4
        for: 5m
        labels: { severity: page }
        annotations:
          summary: "1h error budget burn exceeds 14.4x (99.9% SLO)"

      - alert: NexusPayLatencyP95SloBreach
        expr: |
          histogram_quantile(0.95,
            sum by (le, service) (rate(http_server_requests_seconds_bucket{job="nexuspay-platform"}[5m]))) > 0.2
        for: 5m
        labels: { severity: warning }
        annotations:
          summary: "{{ $labels.service }} p95 latency exceeded 200ms SLO"

      - alert: NexusPayHikariSaturation
        expr: |
          hikaricp_connections_active{job="nexuspay-platform"}
          / clamp_min(hikaricp_connections_max{job="nexuspay-platform"}, 1) > 0.85
        for: 3m
        labels: { severity: warning }
        annotations:
          summary: "{{ $labels.service }} HikariCP pool utilization above 85%"
```

## 5. Correlating Grafana Panels with Jaeger Traces

1. When a latency spike or `5xx` error appears on a panel, note the **time window** and **`$service`** label.
2. Open Grafana **Explore**, switch the datasource dropdown from **Prometheus** to **Jaeger** (pre-provisioned at `http://jaeger:16686`).
3. Filter by `Service = <service>`, set **Lookback** to the spike window, and optionally add `Min Duration = 200ms` or tag `error=true`.
4. Alternatively, copy the `X-Correlation-Id` / `traceId` from the API Gateway response header or structured JSON log line directly into Jaeger's **Trace ID** lookup box.

## 6. Importing into Cloud Grafana / GCP Cloud Monitoring

Both dashboard JSON files use portable template variables (`$datasource` of type `prometheus`), so no hardcoded local UID breaks on import:

- **AWS Managed Grafana**: Workspace → **Dashboards → New → Import → Upload JSON file** → select your Amazon Managed Prometheus (AMP) datasource when prompted.
- **Grafana Cloud**: Same import flow; verify Prometheus scrape labels map `service` and `tier` (or adjust `relabel_configs` in Grafana Alloy / Prometheus Agent).
- **GCP Cloud Monitoring**: Import via **Dashboards → Import Grafana JSON** (or Managed Service for Prometheus Grafana UI), selecting the GMP Prometheus-compatible datasource.
