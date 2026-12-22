import http from "k6/http";
import { check, group, sleep } from "k6";
import { Rate, Trend } from "k6/metrics";

/**
 * Reproducible k6 load benchmark for NexusPay CP ledger writes vs AP account reads.
 *
 * Usage:
 *   k6 run -e BASE_URL=http://localhost:8080 -e JWT_TOKEN=<token> perf/k6/ledger-and-query-benchmark.js
 */
const BASE_URL = __ENV.BASE_URL || "http://localhost:8080";
const JWT_TOKEN = __ENV.JWT_TOKEN || "";
const ACCOUNT_ID = __ENV.ACCOUNT_ID || "11111111-1111-1111-1111-111111111111";
const DEST_ACCOUNT_ID = __ENV.DEST_ACCOUNT_ID || "22222222-2222-2222-2222-222222222222";

const cpErrorRate = new Rate("nexuspay_cp_error_rate");
const apErrorRate = new Rate("nexuspay_ap_error_rate");
const cpLatency = new Trend("nexuspay_cp_transfer_duration_ms", true);
const apLatency = new Trend("nexuspay_ap_balance_duration_ms", true);

export const options = {
  scenarios: {
    ap_reads: {
      executor: "ramping-vus",
      exec: "apReadScenario",
      startVUs: 5,
      stages: [
        { duration: "15s", target: 50 },
        { duration: "30s", target: 100 },
        { duration: "15s", target: 0 },
      ],
    },
    cp_writes: {
      executor: "constant-arrival-rate",
      exec: "cpWriteScenario",
      rate: 25,
      timeUnit: "1s",
      duration: "60s",
      preAllocatedVUs: 15,
      maxVUs: 60,
    },
  },
  thresholds: {
    nexuspay_ap_error_rate: ["rate<0.01"],
    nexuspay_cp_error_rate: ["rate<0.05"],
    nexuspay_ap_balance_duration_ms: ["p(95)<150", "p(99)<300"],
    nexuspay_cp_transfer_duration_ms: ["p(95)<500", "p(99)<1000"],
  },
};

function authHeaders(extra = {}) {
  const headers = Object.assign(
    {
      "Content-Type": "application/json",
      "X-API-Version": "v1",
      "X-Correlation-Id": `k6-${__VU}-${__ITER}-${Date.now()}`,
    },
    extra
  );
  if (JWT_TOKEN) {
    headers["Authorization"] = `Bearer ${JWT_TOKEN}`;
  }
  return headers;
}

export function apReadScenario() {
  group("AP Account Balance Read (cache-aside)", () => {
    const res = http.get(`${BASE_URL}/api/v1/accounts/${ACCOUNT_ID}`, {
      headers: authHeaders(),
      tags: { path: "ap_read" },
    });
    apLatency.add(res.timings.duration);
    const ok = check(res, {
      "status is 200": (r) => r.status === 200,
    });
    apErrorRate.add(!ok);
  });
  sleep(0.1);
}

export function cpWriteScenario() {
  group("CP Ledger Transfer Write (optimistic lock + idempotency)", () => {
    const idempotencyKey = `k6-${__VU}-${__ITER}-${Date.now()}`;
    const payload = JSON.stringify({
      sourceAccountId: ACCOUNT_ID,
      destinationAccountId: DEST_ACCOUNT_ID,
      amount: 1.0,
      currency: "USD",
      description: "k6 virtual threads benchmark transfer",
    });
    const res = http.post(`${BASE_URL}/api/v1/ledger/transfers`, payload, {
      headers: authHeaders({ "X-Idempotency-Key": idempotencyKey }),
      tags: { path: "cp_write" },
    });
    cpLatency.add(res.timings.duration);
    const ok = check(res, {
      "status is 201 or 409 (lock retry)": (r) => r.status === 201 || r.status === 409,
    });
    cpErrorRate.add(!ok);
  });
}
