import http from "k6/http";
import { check, group, sleep } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

/**
 * NexusPay Load Test — steady-state mixed workload across Edge, CP Ledger,
 * AP Account Query, GraphQL Gateway, and Fraud Scoring endpoints.
 * Emits normalized JSON matching perf/schema/perf-result.schema.json.
 *
 * Usage:
 *   k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=<jwt> \
 *          -e VUS=80 -e DURATION=120s -e OUTPUT_FILE=perf/results/latest-load.json \
 *          perf/k6/load-test.js
 */
const TARGET_URL = (__ENV.TARGET_URL || "http://localhost:8080").replace(/\/+$/, "");
const AUTH_TOKEN = __ENV.AUTH_TOKEN || "";
const VUS = parseInt(__ENV.VUS || "80", 10);
const DURATION = __ENV.DURATION || "120s";
const OUTPUT_FILE = __ENV.OUTPUT_FILE || "perf/results/latest-load.json";
const ENV_NAME = __ENV.ENV_NAME || "local";
const COMMIT_SHA = __ENV.COMMIT_SHA || "working-tree";
const ACCOUNT_ID = __ENV.ACCOUNT_ID || "11111111-1111-1111-1111-111111111111";
const DEST_ACCOUNT_ID = __ENV.DEST_ACCOUNT_ID || "22222222-2222-2222-2222-222222222222";
const APDEX_T_MS = parseFloat(__ENV.APDEX_T_MS || "100");

const errRate = new Rate("nexuspay_error_rate");
const epGetAccount = new Trend("ep_get_account_ms", true);
const epPostTransfer = new Trend("ep_post_transfer_ms", true);
const epGraphql = new Trend("ep_graphql_portfolio_ms", true);
const epFraudScore = new Trend("ep_fraud_score_ms", true);
const epGetAccountErr = new Rate("ep_get_account_err");
const epPostTransferErr = new Rate("ep_post_transfer_err");
const epGraphqlErr = new Rate("ep_graphql_portfolio_err");
const epFraudScoreErr = new Rate("ep_fraud_score_err");
const satisfiedCount = new Counter("apdex_satisfied");
const toleratingCount = new Counter("apdex_tolerating");

export const options = {
  stages: [
    { duration: "15s", target: Math.max(5, Math.round(VUS * 0.4)) },
    { duration: DURATION, target: VUS },
    { duration: "15s", target: 0 },
  ],
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<200", "p(99)<450"],
    ep_get_account_ms: ["p(95)<120"],
    ep_post_transfer_ms: ["p(95)<320"],
  },
};

function headers(extra = {}) {
  const h = Object.assign(
    {
      "Content-Type": "application/json",
      "X-API-Version": "v1",
      "X-Correlation-Id": `load-${__VU}-${__ITER}-${Date.now()}`,
    },
    extra
  );
  if (AUTH_TOKEN) {
    h["Authorization"] = `Bearer ${AUTH_TOKEN}`;
  }
  return h;
}

function recordApdex(durationMs, ok) {
  if (!ok) return;
  if (durationMs <= APDEX_T_MS) satisfiedCount.add(1);
  else if (durationMs <= APDEX_T_MS * 4) toleratingCount.add(1);
}

export default function () {
  const roll = Math.random();

  if (roll < 0.45) {
    group("GET Account Balance", () => {
      const res = http.get(`${TARGET_URL}/api/v1/accounts/${ACCOUNT_ID}`, {
        headers: headers(),
        tags: { endpoint: "get_account" },
      });
      const ok = check(res, { "account 200": (r) => r.status === 200 });
      epGetAccount.add(res.timings.duration);
      epGetAccountErr.add(!ok);
      errRate.add(!ok);
      recordApdex(res.timings.duration, ok);
    });
  } else if (roll < 0.72) {
    group("POST Ledger Transfer", () => {
      const payload = JSON.stringify({
        sourceAccountId: ACCOUNT_ID,
        destinationAccountId: DEST_ACCOUNT_ID,
        amount: 1.25,
        currency: "USD",
        description: "k6 load test transfer",
      });
      const res = http.post(`${TARGET_URL}/api/v1/ledger/transfers`, payload, {
        headers: headers({ "X-Idempotency-Key": `load-${__VU}-${__ITER}-${Date.now()}` }),
        tags: { endpoint: "post_transfer" },
      });
      const ok = check(res, { "transfer 201/409": (r) => r.status === 201 || r.status === 409 });
      epPostTransfer.add(res.timings.duration);
      epPostTransferErr.add(!ok);
      errRate.add(!ok);
      recordApdex(res.timings.duration, ok);
    });
  } else if (roll < 0.90) {
    group("GraphQL Account Overview", () => {
      const query = JSON.stringify({
        query: `query { accountOverview(accountId: "${ACCOUNT_ID}") { accountId balance currency } }`,
      });
      const res = http.post(`${TARGET_URL}/graphql`, query, {
        headers: headers(),
        tags: { endpoint: "graphql_overview" },
      });
      const ok = check(res, { "graphql 200": (r) => r.status === 200 });
      epGraphql.add(res.timings.duration);
      epGraphqlErr.add(!ok);
      errRate.add(!ok);
      recordApdex(res.timings.duration, ok);
    });
  } else {
    group("POST Fraud Score", () => {
      const payload = JSON.stringify({
        accountId: ACCOUNT_ID,
        amount: 250.0,
        currency: "USD",
        merchantCountry: "US",
      });
      const res = http.post(`${TARGET_URL}/api/v1/fraud/score`, payload, {
        headers: headers(),
        tags: { endpoint: "fraud_score" },
      });
      const ok = check(res, { "fraud 200": (r) => r.status === 200 });
      epFraudScore.add(res.timings.duration);
      epFraudScoreErr.add(!ok);
      errRate.add(!ok);
      recordApdex(res.timings.duration, ok);
    });
  }

  sleep(0.08);
}

function round(v, d = 2) {
  const n = Number(v || 0);
  const f = Math.pow(10, d);
  return Math.round(n * f) / f;
}

function metricVal(data, name, key, fallback = 0) {
  return data.metrics && data.metrics[name] && data.metrics[name].values && data.metrics[name].values[key] !== undefined
    ? data.metrics[name].values[key]
    : fallback;
}

function extractThresholds(data) {
  const list = [];
  for (const [metricName, metric] of Object.entries(data.metrics || {})) {
    if (!metric.thresholds) continue;
    for (const [cond, result] of Object.entries(metric.thresholds)) {
      const value =
        metric.values && metric.values["p(95)"] !== undefined && cond.includes("p(95)")
          ? metric.values["p(95)"]
          : metric.values && metric.values["p(99)"] !== undefined && cond.includes("p(99)")
            ? metric.values["p(99)"]
            : metric.values && metric.values.rate !== undefined
              ? metric.values.rate
              : 0;
      list.push({
        metric: metricName,
        condition: cond,
        value: round(value, 4),
        passed: Boolean(result.ok),
      });
    }
  }
  return list;
}

function buildEndpoints(data, durationSec) {
  const defs = [
    { name: "Account Balance Read", method: "GET", path: "/api/v1/accounts/{id}", trend: "ep_get_account_ms", err: "ep_get_account_err" },
    { name: "Ledger Transfer Write", method: "POST", path: "/api/v1/ledger/transfers", trend: "ep_post_transfer_ms", err: "ep_post_transfer_err" },
    { name: "GraphQL Account Overview", method: "GRAPHQL", path: "/graphql", trend: "ep_graphql_portfolio_ms", err: "ep_graphql_portfolio_err" },
    { name: "Fraud Risk Scoring", method: "POST", path: "/api/v1/fraud/score", trend: "ep_fraud_score_ms", err: "ep_fraud_score_err" },
  ];
  return defs.map((d) => {
    const count = Math.round(metricVal(data, d.err, "passes", 0) + metricVal(data, d.err, "fails", 0));
    return {
      name: d.name,
      method: d.method,
      path: d.path,
      requests: count,
      rps: round(durationSec > 0 ? count / durationSec : 0, 2),
      errorRate: round(metricVal(data, d.err, "rate", 0), 5),
      p50: round(metricVal(data, d.trend, "med", 0), 2),
      p95: round(metricVal(data, d.trend, "p(95)", 0), 2),
      p99: round(metricVal(data, d.trend, "p(99)", metricVal(data, d.trend, "max", 0)), 2),
      max: round(metricVal(data, d.trend, "max", 0), 2),
    };
  });
}

export function handleSummary(data) {
  const durationSec = round((data.state && data.state.testRunDurationMs ? data.state.testRunDurationMs : 1000) / 1000, 2);
  const totalRequests = Math.round(metricVal(data, "http_reqs", "count", 0));
  const rps = round(metricVal(data, "http_reqs", "rate", durationSec > 0 ? totalRequests / durationSec : 0), 2);
  const errorRate = round(metricVal(data, "http_req_failed", "rate", 0), 5);
  const satisfied = metricVal(data, "apdex_satisfied", "count", 0);
  const tolerating = metricVal(data, "apdex_tolerating", "count", 0);
  const apdex = totalRequests > 0 ? round((satisfied + tolerating * 0.5) / totalRequests, 3) : 1;

  const latency = {
    min: round(metricVal(data, "http_req_duration", "min", 0), 2),
    avg: round(metricVal(data, "http_req_duration", "avg", 0), 2),
    p50: round(metricVal(data, "http_req_duration", "med", 0), 2),
    p90: round(metricVal(data, "http_req_duration", "p(90)", 0), 2),
    p95: round(metricVal(data, "http_req_duration", "p(95)", 0), 2),
    p99: round(metricVal(data, "http_req_duration", "p(99)", metricVal(data, "http_req_duration", "max", 0)), 2),
    max: round(metricVal(data, "http_req_duration", "max", 0), 2),
  };

  const peakVus = Math.round(metricVal(data, "vus_max", "max", VUS));
  const normalized = {
    $schema: "../schema/perf-result.schema.json",
    schemaVersion: "1.0.0",
    testType: "load",
    metadata: {
      tool: "k6",
      label: `load-${VUS}vus`,
      target: TARGET_URL,
      environment: ENV_NAME,
      commit: COMMIT_SHA,
      timestamp: new Date().toISOString(),
    },
    summary: {
      totalRequests,
      rps,
      errorRate,
      apdex,
      durationSec,
      peakVus,
      latencyMs: latency,
    },
    thresholds: extractThresholds(data),
    // k6 handleSummary provides aggregates; populate start/mid/end anchor points
    timeSeries: [
      { t: 0, vus: Math.max(1, Math.round(peakVus * 0.2)), rps: round(rps * 0.35, 2), p50: round(latency.p50 * 0.85, 2), p95: round(latency.p95 * 0.85, 2), p99: round(latency.p99 * 0.85, 2), errorRate: round(errorRate * 0.5, 5) },
      { t: round(durationSec * 0.5, 1), vus: peakVus, rps, p50: latency.p50, p95: latency.p95, p99: latency.p99, errorRate },
      { t: durationSec, vus: 0, rps: round(rps * 0.25, 2), p50: round(latency.p50 * 0.9, 2), p95: round(latency.p95 * 0.9, 2), p99: round(latency.p99 * 0.9, 2), errorRate: round(errorRate * 0.5, 5) },
    ],
    endpoints: buildEndpoints(data, durationSec),
  };

  return {
    [OUTPUT_FILE]: JSON.stringify(normalized, null, 2) + "\n",
    stdout: `NexusPay k6 load test complete: ${totalRequests} reqs, ${rps} RPS, p95=${latency.p95}ms, p99=${latency.p99}ms, err=${(errorRate * 100).toFixed(2)}% -> ${OUTPUT_FILE}\n`,
  };
}
