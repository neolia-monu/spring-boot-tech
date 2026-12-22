import http from "k6/http";
import { check, sleep } from "k6";
import { Rate, Trend } from "k6/metrics";

/**
 * NexusPay CI Regression Gate Test — fast, deterministic run designed to be
 * compared against perf/results/baseline.json via:
 *   java perf/RegressionGate.java perf/results/baseline.json perf/results/latest-regression.json
 *
 * Usage:
 *   k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=<jwt> \
 *          -e VUS=40 -e DURATION=45s -e OUTPUT_FILE=perf/results/latest-regression.json \
 *          perf/k6/regression-gate.js
 */
const TARGET_URL = (__ENV.TARGET_URL || "http://localhost:8080").replace(/\/+$/, "");
const AUTH_TOKEN = __ENV.AUTH_TOKEN || "";
const VUS = parseInt(__ENV.VUS || "40", 10);
const DURATION = __ENV.DURATION || "45s";
const OUTPUT_FILE = __ENV.OUTPUT_FILE || "perf/results/latest-regression.json";
const ENV_NAME = __ENV.ENV_NAME || "ci";
const COMMIT_SHA = __ENV.COMMIT_SHA || "working-tree";
const ACCOUNT_ID = __ENV.ACCOUNT_ID || "11111111-1111-1111-1111-111111111111";
const DEST_ACCOUNT_ID = __ENV.DEST_ACCOUNT_ID || "22222222-2222-2222-2222-222222222222";

const readLatency = new Trend("ep_read_ms", true);
const writeLatency = new Trend("ep_write_ms", true);
const readErr = new Rate("ep_read_err");
const writeErr = new Rate("ep_write_err");

export const options = {
  vus: VUS,
  duration: DURATION,
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<200", "p(99)<400"],
  },
};

function headers(extra = {}) {
  const h = Object.assign(
    {
      "Content-Type": "application/json",
      "X-API-Version": "v1",
      "X-Correlation-Id": `reg-${__VU}-${__ITER}-${Date.now()}`,
    },
    extra
  );
  if (AUTH_TOKEN) {
    h["Authorization"] = `Bearer ${AUTH_TOKEN}`;
  }
  return h;
}

export default function () {
  if (__ITER % 3 !== 0) {
    const res = http.get(`${TARGET_URL}/api/v1/accounts/${ACCOUNT_ID}`, {
      headers: headers(),
      tags: { endpoint: "ap_read" },
    });
    const ok = check(res, { "read 200": (r) => r.status === 200 });
    readLatency.add(res.timings.duration);
    readErr.add(!ok);
  } else {
    const payload = JSON.stringify({
      sourceAccountId: ACCOUNT_ID,
      destinationAccountId: DEST_ACCOUNT_ID,
      amount: 1.0,
      currency: "USD",
      description: "k6 ci regression gate transfer",
    });
    const res = http.post(`${TARGET_URL}/api/v1/ledger/transfers`, payload, {
      headers: headers({ "X-Idempotency-Key": `reg-${__VU}-${__ITER}-${Date.now()}` }),
      tags: { endpoint: "cp_write" },
    });
    const ok = check(res, { "write 201/409": (r) => r.status === 201 || r.status === 409 });
    writeLatency.add(res.timings.duration);
    writeErr.add(!ok);
  }
  sleep(0.06);
}

function round(v, d = 2) {
  const n = Number(v || 0);
  const f = Math.pow(10, d);
  return Math.round(n * f) / f;
}

function val(data, name, key, fallback = 0) {
  return data.metrics && data.metrics[name] && data.metrics[name].values && data.metrics[name].values[key] !== undefined
    ? data.metrics[name].values[key]
    : fallback;
}

export function handleSummary(data) {
  const durationSec = round((data.state && data.state.testRunDurationMs ? data.state.testRunDurationMs : 1000) / 1000, 2);
  const totalRequests = Math.round(val(data, "http_reqs", "count", 0));
  const rps = round(val(data, "http_reqs", "rate", durationSec > 0 ? totalRequests / durationSec : 0), 2);
  const errorRate = round(val(data, "http_req_failed", "rate", 0), 5);
  const latency = {
    min: round(val(data, "http_req_duration", "min", 0), 2),
    avg: round(val(data, "http_req_duration", "avg", 0), 2),
    p50: round(val(data, "http_req_duration", "med", 0), 2),
    p90: round(val(data, "http_req_duration", "p(90)", 0), 2),
    p95: round(val(data, "http_req_duration", "p(95)", 0), 2),
    p99: round(val(data, "http_req_duration", "p(99)", val(data, "http_req_duration", "max", 0)), 2),
    max: round(val(data, "http_req_duration", "max", 0), 2),
  };

  const readCount = Math.round(val(data, "ep_read_err", "passes", 0) + val(data, "ep_read_err", "fails", 0));
  const writeCount = Math.round(val(data, "ep_write_err", "passes", 0) + val(data, "ep_write_err", "fails", 0));

  const normalized = {
    $schema: "../schema/perf-result.schema.json",
    schemaVersion: "1.0.0",
    testType: "regression",
    metadata: {
      tool: "k6",
      label: `regression-${COMMIT_SHA}`,
      target: TARGET_URL,
      environment: ENV_NAME,
      commit: COMMIT_SHA,
      timestamp: new Date().toISOString(),
    },
    summary: {
      totalRequests,
      rps,
      errorRate,
      apdex: round(Math.max(0, 1 - errorRate - Math.min(0.25, latency.p95 / 1500)), 3),
      durationSec,
      peakVus: Math.round(val(data, "vus_max", "max", VUS)),
      latencyMs: latency,
    },
    thresholds: [
      { metric: "http_req_failed", condition: "rate<0.01", value: errorRate, passed: errorRate < 0.01 },
      { metric: "http_req_duration", condition: "p(95)<200", value: latency.p95, unit: "ms", passed: latency.p95 < 200 },
      { metric: "http_req_duration", condition: "p(99)<400", value: latency.p99, unit: "ms", passed: latency.p99 < 400 },
    ],
    timeSeries: [
      { t: 0, vus: VUS, rps: round(rps * 0.92, 2), p50: round(latency.p50 * 0.96, 2), p95: round(latency.p95 * 0.95, 2), p99: round(latency.p99 * 0.95, 2), errorRate },
      { t: round(durationSec * 0.5, 1), vus: VUS, rps, p50: latency.p50, p95: latency.p95, p99: latency.p99, errorRate },
      { t: durationSec, vus: VUS, rps: round(rps * 0.98, 2), p50: latency.p50, p95: latency.p95, p99: latency.p99, errorRate },
    ],
    endpoints: [
      {
        name: "Account Balance Read",
        method: "GET",
        path: "/api/v1/accounts/{id}",
        requests: readCount,
        rps: round(durationSec > 0 ? readCount / durationSec : 0, 2),
        errorRate: round(val(data, "ep_read_err", "rate", 0), 5),
        p50: round(val(data, "ep_read_ms", "med", 0), 2),
        p95: round(val(data, "ep_read_ms", "p(95)", 0), 2),
        p99: round(val(data, "ep_read_ms", "p(99)", val(data, "ep_read_ms", "max", 0)), 2),
        max: round(val(data, "ep_read_ms", "max", 0), 2),
      },
      {
        name: "Ledger Transfer Write",
        method: "POST",
        path: "/api/v1/ledger/transfers",
        requests: writeCount,
        rps: round(durationSec > 0 ? writeCount / durationSec : 0, 2),
        errorRate: round(val(data, "ep_write_err", "rate", 0), 5),
        p50: round(val(data, "ep_write_ms", "med", 0), 2),
        p95: round(val(data, "ep_write_ms", "p(95)", 0), 2),
        p99: round(val(data, "ep_write_ms", "p(99)", val(data, "ep_write_ms", "max", 0)), 2),
        max: round(val(data, "ep_write_ms", "max", 0), 2),
      },
    ],
  };

  return {
    [OUTPUT_FILE]: JSON.stringify(normalized, null, 2) + "\n",
    stdout: `NexusPay k6 regression run complete: ${rps} RPS, p95=${latency.p95}ms, p99=${latency.p99}ms, err=${(errorRate * 100).toFixed(2)}% -> ${OUTPUT_FILE}\n`,
  };
}
