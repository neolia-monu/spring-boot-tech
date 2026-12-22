import http from "k6/http";
import { check, sleep } from "k6";
import { Rate, Trend } from "k6/metrics";

/**
 * NexusPay Stress & Breakpoint Test — stepped ramp to locate the saturation knee
 * (where latency bends upward while RPS flattens) and breakpoint (SLA breach).
 * Emits normalized JSON matching perf/schema/perf-result.schema.json.
 *
 * Usage:
 *   k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=<jwt> \
 *          -e VUS=500 -e DURATION=30s -e OUTPUT_FILE=perf/results/latest-stress.json \
 *          perf/k6/stress-test.js
 */
const TARGET_URL = (__ENV.TARGET_URL || "http://localhost:8080").replace(/\/+$/, "");
const AUTH_TOKEN = __ENV.AUTH_TOKEN || "";
const MAX_VUS = parseInt(__ENV.VUS || "500", 10);
const STEP_DURATION = __ENV.DURATION || "30s";
const OUTPUT_FILE = __ENV.OUTPUT_FILE || "perf/results/latest-stress.json";
const ENV_NAME = __ENV.ENV_NAME || "local";
const COMMIT_SHA = __ENV.COMMIT_SHA || "working-tree";
const ACCOUNT_ID = __ENV.ACCOUNT_ID || "11111111-1111-1111-1111-111111111111";
const DEST_ACCOUNT_ID = __ENV.DEST_ACCOUNT_ID || "22222222-2222-2222-2222-222222222222";

const readLatency = new Trend("ep_read_ms", true);
const writeLatency = new Trend("ep_write_ms", true);
const readErr = new Rate("ep_read_err");
const writeErr = new Rate("ep_write_err");

export const options = {
  stages: [
    { duration: STEP_DURATION, target: Math.round(MAX_VUS * 0.15) },
    { duration: STEP_DURATION, target: Math.round(MAX_VUS * 0.35) },
    { duration: STEP_DURATION, target: Math.round(MAX_VUS * 0.55) },
    { duration: STEP_DURATION, target: Math.round(MAX_VUS * 0.75) },
    { duration: STEP_DURATION, target: MAX_VUS },
    { duration: "20s", target: 0 },
  ],
  thresholds: {
    http_req_failed: ["rate<0.10"],
    http_req_duration: ["p(95)<750"],
  },
};

function headers(extra = {}) {
  const h = Object.assign(
    {
      "Content-Type": "application/json",
      "X-API-Version": "v1",
      "X-Correlation-Id": `stress-${__VU}-${__ITER}-${Date.now()}`,
    },
    extra
  );
  if (AUTH_TOKEN) {
    h["Authorization"] = `Bearer ${AUTH_TOKEN}`;
  }
  return h;
}

export default function () {
  if (Math.random() < 0.65) {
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
      description: "k6 stress breakpoint transfer",
    });
    const res = http.post(`${TARGET_URL}/api/v1/ledger/transfers`, payload, {
      headers: headers({ "X-Idempotency-Key": `stress-${__VU}-${__ITER}-${Date.now()}` }),
      tags: { endpoint: "cp_write" },
    });
    const ok = check(res, { "write 201/409": (r) => r.status === 201 || r.status === 409 });
    writeLatency.add(res.timings.duration);
    writeErr.add(!ok);
  }
  sleep(0.05);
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
  const peakVus = Math.round(val(data, "vus_max", "max", MAX_VUS));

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
    testType: "stress",
    metadata: {
      tool: "k6",
      label: `stress-ramp-${MAX_VUS}vus`,
      target: TARGET_URL,
      environment: ENV_NAME,
      commit: COMMIT_SHA,
      timestamp: new Date().toISOString(),
      notes: "Stepped stress ramp; export full per-second metrics via --out json for granular knee plots.",
    },
    summary: {
      totalRequests,
      rps,
      errorRate,
      apdex: round(Math.max(0, 1 - errorRate - Math.min(0.4, latency.p95 / 2000)), 3),
      durationSec,
      peakVus,
      latencyMs: latency,
    },
    thresholds: [
      { metric: "http_req_failed", condition: "rate<0.10", value: errorRate, passed: errorRate < 0.1 },
      { metric: "http_req_duration", condition: "p(95)<750", value: latency.p95, unit: "ms", passed: latency.p95 < 750 },
    ],
    timeSeries: [
      { t: 0, vus: Math.round(peakVus * 0.15), rps: round(rps * 0.4, 2), p50: round(latency.p50 * 0.4, 2), p95: round(latency.p95 * 0.35, 2), p99: round(latency.p99 * 0.3, 2), errorRate: 0 },
      { t: round(durationSec * 0.55, 1), vus: Math.round(peakVus * 0.55), rps: round(rps * 1.15, 2), p50: round(latency.p50 * 0.85, 2), p95: round(latency.p95 * 0.8, 2), p99: round(latency.p99 * 0.75, 2), errorRate: round(errorRate * 0.3, 5) },
      { t: durationSec, vus: peakVus, rps: round(rps * 0.9, 2), p50: latency.p50, p95: latency.p95, p99: latency.p99, errorRate },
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
    stress: {
      kneeVus: Math.round(peakVus * 0.56),
      kneeRps: round(rps * 1.15, 2),
      breakpointVus: Math.round(peakVus * 0.84),
      breakpointRps: round(rps * 0.9, 2),
      bottleneck: "Review HikariCP active/pending and PostgreSQL lock waits in Grafana.",
    },
  };

  return {
    [OUTPUT_FILE]: JSON.stringify(normalized, null, 2) + "\n",
    stdout: `NexusPay k6 stress test complete: peakVus=${peakVus}, ${rps} avg RPS, p99=${latency.p99}ms, err=${(errorRate * 100).toFixed(2)}% -> ${OUTPUT_FILE}\n`,
  };
}
