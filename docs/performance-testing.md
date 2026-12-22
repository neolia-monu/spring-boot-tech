# Performance Testing & Regression Engineering Guide

NexusPay uses a **tech-agnostic performance contract** so load, stress, soak, spike, and CI regression runs from **k6, JMeter, Gatling, Locust, Vegeta, Java, Go, Python, or Node.js** all flow into the exact same CLI gate and interactive dashboard.

## 1. Architecture

```text
[ k6 | JMeter | Gatling | Locust | Java ]
                  │
                  ▼  (normalized JSON)
   perf/schema/perf-result.schema.json
                  │
        ┌─────────┴──────────┐
        ▼                    ▼
 perf/RegressionGate.java   perf/dashboard/index.html
  (CI exit 0 / exit 1)     (100% offline interactive UI)
```

| File | Purpose |
| :--- | :--- |
| [`perf/schema/perf-result.schema.json`](../perf/schema/perf-result.schema.json) | JSON Schema (draft 2020-12) defining `metadata`, `summary`, `thresholds`, `timeSeries`, `endpoints`, and optional `stress` metadata |
| [`perf/k6/load-test.js`](../perf/k6/load-test.js) | Steady-state mixed workload (AP reads, CP ledger transfers, GraphQL, Fraud scoring) |
| [`perf/k6/stress-test.js`](../perf/k6/stress-test.js) | Stepped concurrency ramp to locate the saturation knee and breakpoint |
| [`perf/k6/regression-gate.js`](../perf/k6/regression-gate.js) | Fast deterministic CI regression suite |
| [`perf/RegressionGate.java`](../perf/RegressionGate.java) | Zero-dependency Java 21 single-file CLI comparing baseline vs candidate runs |
| [`perf/results/`](../perf/results/) | Pre-populated normalized runs (`baseline.json`, `candidate.json`, `candidate-regression.json`, `stress-run.json`) + `sample-runs-bundle.js` |
| [`perf/dashboard/index.html`](../perf/dashboard/index.html) | Offline-safe dark-theme interactive dashboard (zero CDN links) |
| [`perf/VirtualThreadsBench.java`](../perf/VirtualThreadsBench.java) | Existing Java 21 Virtual Threads vs fixed platform pool harness |

## 2. Normalized JSON Schema

Every run produces a single JSON object containing:

- `testType`: `"load" | "stress" | "soak" | "spike" | "regression"`
- `metadata`: `tool`, `target`, `environment`, `commit`, `timestamp` (plus optional `toolVersion`, `runId`, `label`, `notes`)
- `summary`: `totalRequests`, `rps`, `errorRate` (fraction in `[0, 1]`), `apdex`, `durationSec`, `peakVus`, `latencyMs` (`min`, `avg`, `p50`, `p90`, `p95`, `p99`, `max`)
- `thresholds[]`: `{ metric, condition, value, unit?, passed }`
- `timeSeries[]`: `{ t, vus, rps, p50, p95, p99, errorRate }`
- `endpoints[]`: `{ name, method, path, requests, rps, errorRate, p50, p95, p99, max? }`
- `stress?`: `{ kneeVus, kneeRps, breakpointVus, breakpointRps, bottleneck }`

## 3. Running k6 Suites

All scripts share consistent environment variables:

| Variable | Default | Description |
| :--- | :--- | :--- |
| `TARGET_URL` | `http://localhost:8080` | Edge gateway URL |
| `AUTH_TOKEN` | `""` | Optional JWT Bearer token |
| `VUS` | Script-specific (`80` / `500` / `40`) | Peak virtual users |
| `DURATION` | Script-specific (`120s` / `30s` / `45s`) | Stage or test duration |
| `OUTPUT_FILE` | `perf/results/latest-*.json` | Normalized JSON output path |
| `ENV_NAME` | `local` / `ci` | Recorded in `metadata.environment` |
| `COMMIT_SHA` | `working-tree` | Recorded in `metadata.commit` |

```bash
# Load test
k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=$JWT \
       -e VUS=100 -e DURATION=120s -e OUTPUT_FILE=perf/results/latest-load.json \
       perf/k6/load-test.js

# Stress & breakpoint ramp
k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=$JWT \
       -e VUS=600 -e DURATION=30s -e OUTPUT_FILE=perf/results/latest-stress.json \
       perf/k6/stress-test.js

# Fast CI regression test
k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=$JWT \
       -e VUS=40 -e DURATION=45s -e COMMIT_SHA=$(git rev-parse --short HEAD) \
       -e OUTPUT_FILE=perf/results/latest-regression.json \
       perf/k6/regression-gate.js
```

## 4. RegressionGate CLI & CI Integration

`perf/RegressionGate.java` requires only JDK 21 — no Maven build or external jars:

```bash
# Passing candidate (exits 0)
java perf/RegressionGate.java perf/results/baseline.json perf/results/candidate.json

# Regressed demo candidate (exits 1 — catches breach!)
java perf/RegressionGate.java perf/results/baseline.json perf/results/candidate-regression.json

# Custom thresholds + JSON diff artifact
java perf/RegressionGate.java perf/results/baseline.json perf/results/latest-regression.json \
  --max-p95-pct=10 --max-p99-pct=15 --max-error-pct=1.0 --min-rps-pct=-10 \
  --out=perf/results/diff.json
```

| Flag | Default | Meaning |
| :--- | ---: | :--- |
| `--max-p95-pct` | `10` | Max allowed `p95` latency regression % |
| `--max-p99-pct` | `15` | Max allowed `p99` latency regression % |
| `--max-error-pct` | `1.0` | Max allowed candidate error rate (%) |
| `--min-rps-pct` | `-10` | Min allowed throughput delta % |
| `--out` | *(none)* | Write structured JSON diff report |

Exit codes: `0` = PASS, `1` = BREACH, `2` = usage/IO/JSON error.

### GitHub Actions Example

```yaml
- name: Run k6 regression suite
  run: |
    k6 run -e TARGET_URL=http://localhost:8080 \
           -e COMMIT_SHA=${{ github.sha }} \
           -e OUTPUT_FILE=perf/results/latest-regression.json \
           perf/k6/regression-gate.js

- name: Enforce performance regression gate
  run: |
    java perf/RegressionGate.java \
      perf/results/baseline.json \
      perf/results/latest-regression.json \
      --max-p95-pct=10 --max-p99-pct=15 --max-error-pct=1.0 --min-rps-pct=-10 \
      --out=perf/results/diff.json
```

## 5. Interactive Performance Dashboard

Open [`perf/dashboard/index.html`](../perf/dashboard/index.html) directly in any browser — no server or internet connection required (`sample-runs-bundle.js` prevents `file://` CORS errors, and all charts are inline SVG with zero CDN links):

- **Overview**: KPI tiles, latency percentile & throughput/VU timelines, SLA checklist, baseline vs candidate metadata.
- **Load Testing**: Inspect any run, filter endpoint table by method/path, view error rate timeline.
- **Stress & Breakpoint**: Annotated saturation knee (`kneeVus`) and breakpoint (`breakpointVus`) curves plus Virtual Threads / HikariCP bottleneck notes.
- **Regression Diff**: Live threshold tuning matching `RegressionGate.java`, delta % pills, endpoint-level p95/p99 diff table, copyable CLI command, and **Export Diff** JSON download.
- **Import JSON**: Drag-and-drop or paste JSON from any tool, live schema validation, load directly into Baseline / Candidate / Stress slots, and copy starter snippets for **k6, JMeter, Gatling, Locust, and Java**.

## 6. Adding Adapters for Other Tools

Any harness can integrate by emitting JSON matching [`perf/schema/perf-result.schema.json`](../perf/schema/perf-result.schema.json):

- **JMeter**: Parse the `.jtl` CSV file in Python/Node, compute `p50/p90/p95/p99` from `elapsed`, and set `errorRate = failures / total`.
- **Gatling**: Map `js/global_stats.json` fields (`percentiles1..4`, `meanNumberOfRequestsPerSecond`) into `summary`.
- **Locust**: Attach an `@events.quitting` listener reading `environment.stats.total.get_response_time_percentile(...)`.
- **Vegeta / wrk / Go / Java**: Serialize histogram percentiles into `summary.latencyMs` and optionally include per-bucket samples in `timeSeries[]`.

Ready-to-copy adapter snippets are built right into the dashboard's **Import JSON** tab.
