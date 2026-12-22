// Auto-generated from perf/results/*.json for offline file:// loading.
window.NEXUSPAY_PERF_SAMPLES = {
  "baseline": {
    "$schema": "../schema/perf-result.schema.json",
    "schemaVersion": "1.0.0",
    "testType": "load",
    "metadata": {
      "tool": "k6",
      "toolVersion": "0.55.0",
      "runId": "run-baseline-v2.0.0",
      "label": "v2.0.0 Baseline (Virtual Threads + HikariCP-20)",
      "target": "http://localhost:8080",
      "environment": "staging",
      "commit": "deacbc7",
      "timestamp": "2026-12-20T14:30:00Z",
      "notes": "Steady-state mixed workload: 45% AP reads (Redis cache-aside), 27% CP ledger transfers, 18% GraphQL, 10% Fraud scoring."
    },
    "summary": {
      "totalRequests": 148200,
      "rps": 1235.0,
      "errorRate": 0.0021,
      "apdex": 0.946,
      "durationSec": 120,
      "peakVus": 100,
      "latencyMs": {
        "min": 4.2,
        "avg": 48.6,
        "p50": 34.5,
        "p90": 92.4,
        "p95": 118.2,
        "p99": 214.8,
        "max": 486.0
      }
    },
    "thresholds": [
      {
        "metric": "http_req_failed",
        "condition": "rate<0.01",
        "value": 0.0021,
        "unit": "ratio",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(95)<200",
        "value": 118.2,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(99)<450",
        "value": 214.8,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "nexuspay_ap_balance_duration_ms",
        "condition": "p(95)<150",
        "value": 31.4,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "nexuspay_cp_transfer_duration_ms",
        "condition": "p(95)<500",
        "value": 196.5,
        "unit": "ms",
        "passed": true
      }
    ],
    "timeSeries": [
      {
        "t": 0,
        "vus": 10,
        "rps": 210.0,
        "p50": 24.0,
        "p95": 68.5,
        "p99": 128.0,
        "errorRate": 0.0005
      },
      {
        "t": 10,
        "vus": 35,
        "rps": 612.0,
        "p50": 28.4,
        "p95": 84.2,
        "p99": 156.4,
        "errorRate": 0.0011
      },
      {
        "t": 20,
        "vus": 65,
        "rps": 980.0,
        "p50": 31.8,
        "p95": 101.6,
        "p99": 182.0,
        "errorRate": 0.0016
      },
      {
        "t": 30,
        "vus": 90,
        "rps": 1210.0,
        "p50": 33.9,
        "p95": 114.8,
        "p99": 208.5,
        "errorRate": 0.0019
      },
      {
        "t": 40,
        "vus": 100,
        "rps": 1345.0,
        "p50": 35.1,
        "p95": 121.0,
        "p99": 221.2,
        "errorRate": 0.0023
      },
      {
        "t": 50,
        "vus": 100,
        "rps": 1362.0,
        "p50": 35.8,
        "p95": 124.5,
        "p99": 226.0,
        "errorRate": 0.0024
      },
      {
        "t": 60,
        "vus": 100,
        "rps": 1358.0,
        "p50": 35.2,
        "p95": 120.4,
        "p99": 219.6,
        "errorRate": 0.0022
      },
      {
        "t": 70,
        "vus": 100,
        "rps": 1370.0,
        "p50": 34.7,
        "p95": 118.9,
        "p99": 215.4,
        "errorRate": 0.0021
      },
      {
        "t": 80,
        "vus": 100,
        "rps": 1364.0,
        "p50": 34.9,
        "p95": 119.2,
        "p99": 217.8,
        "errorRate": 0.0022
      },
      {
        "t": 90,
        "vus": 100,
        "rps": 1355.0,
        "p50": 34.4,
        "p95": 117.6,
        "p99": 211.0,
        "errorRate": 0.002
      },
      {
        "t": 100,
        "vus": 85,
        "rps": 1188.0,
        "p50": 33.1,
        "p95": 110.2,
        "p99": 198.4,
        "errorRate": 0.0018
      },
      {
        "t": 110,
        "vus": 45,
        "rps": 725.0,
        "p50": 28.9,
        "p95": 86.0,
        "p99": 162.5,
        "errorRate": 0.0012
      },
      {
        "t": 120,
        "vus": 10,
        "rps": 240.0,
        "p50": 24.5,
        "p95": 70.1,
        "p99": 131.0,
        "errorRate": 0.0006
      }
    ],
    "endpoints": [
      {
        "name": "Account Balance Read",
        "method": "GET",
        "path": "/api/v1/accounts/{id}",
        "requests": 66690,
        "rps": 555.75,
        "errorRate": 0.0008,
        "p50": 14.2,
        "p95": 31.4,
        "p99": 58.6,
        "max": 124.0
      },
      {
        "name": "Ledger Transfer Write",
        "method": "POST",
        "path": "/api/v1/ledger/transfers",
        "requests": 40014,
        "rps": 333.45,
        "errorRate": 0.0046,
        "p50": 68.5,
        "p95": 196.5,
        "p99": 342.0,
        "max": 486.0
      },
      {
        "name": "GraphQL Account Overview",
        "method": "GRAPHQL",
        "path": "/graphql",
        "requests": 26676,
        "rps": 222.3,
        "errorRate": 0.0016,
        "p50": 41.0,
        "p95": 98.2,
        "p99": 176.4,
        "max": 312.0
      },
      {
        "name": "Fraud Risk Scoring",
        "method": "POST",
        "path": "/api/v1/fraud/score",
        "requests": 14820,
        "rps": 123.5,
        "errorRate": 0.0022,
        "p50": 46.8,
        "p95": 112.4,
        "p99": 204.2,
        "max": 368.0
      }
    ]
  },
  "candidate": {
    "$schema": "../schema/perf-result.schema.json",
    "schemaVersion": "1.0.0",
    "testType": "regression",
    "metadata": {
      "tool": "k6",
      "toolVersion": "0.55.0",
      "runId": "run-candidate-v2.2.0-pass",
      "label": "v2.2.0 Candidate (PASS \u2014 gRPC + tuned bulkhead)",
      "target": "http://localhost:8080",
      "environment": "staging",
      "commit": "f82a41c",
      "timestamp": "2026-12-22T16:45:00Z",
      "notes": "Enabled gRPC transport on account-query path and tuned Resilience4j bulkhead max-concurrent-calls=16."
    },
    "summary": {
      "totalRequests": 156480,
      "rps": 1304.0,
      "errorRate": 0.0018,
      "apdex": 0.958,
      "durationSec": 120,
      "peakVus": 100,
      "latencyMs": {
        "min": 3.9,
        "avg": 45.1,
        "p50": 32.1,
        "p90": 87.2,
        "p95": 112.6,
        "p99": 201.4,
        "max": 442.0
      }
    },
    "thresholds": [
      {
        "metric": "http_req_failed",
        "condition": "rate<0.01",
        "value": 0.0018,
        "unit": "ratio",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(95)<200",
        "value": 112.6,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(99)<450",
        "value": 201.4,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "nexuspay_ap_balance_duration_ms",
        "condition": "p(95)<150",
        "value": 28.1,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "nexuspay_cp_transfer_duration_ms",
        "condition": "p(95)<500",
        "value": 188.2,
        "unit": "ms",
        "passed": true
      }
    ],
    "timeSeries": [
      {
        "t": 0,
        "vus": 10,
        "rps": 225.0,
        "p50": 22.8,
        "p95": 64.0,
        "p99": 120.2,
        "errorRate": 0.0004
      },
      {
        "t": 10,
        "vus": 35,
        "rps": 648.0,
        "p50": 26.2,
        "p95": 79.4,
        "p99": 146.0,
        "errorRate": 0.0009
      },
      {
        "t": 20,
        "vus": 65,
        "rps": 1042.0,
        "p50": 29.4,
        "p95": 95.8,
        "p99": 170.8,
        "errorRate": 0.0014
      },
      {
        "t": 30,
        "vus": 90,
        "rps": 1285.0,
        "p50": 31.5,
        "p95": 109.2,
        "p99": 195.0,
        "errorRate": 0.0016
      },
      {
        "t": 40,
        "vus": 100,
        "rps": 1418.0,
        "p50": 32.8,
        "p95": 115.6,
        "p99": 206.4,
        "errorRate": 0.002
      },
      {
        "t": 50,
        "vus": 100,
        "rps": 1435.0,
        "p50": 33.0,
        "p95": 117.1,
        "p99": 209.2,
        "errorRate": 0.0021
      },
      {
        "t": 60,
        "vus": 100,
        "rps": 1429.0,
        "p50": 32.4,
        "p95": 114.2,
        "p99": 203.8,
        "errorRate": 0.0019
      },
      {
        "t": 70,
        "vus": 100,
        "rps": 1442.0,
        "p50": 32.0,
        "p95": 112.9,
        "p99": 201.0,
        "errorRate": 0.0018
      },
      {
        "t": 80,
        "vus": 100,
        "rps": 1438.0,
        "p50": 32.2,
        "p95": 113.5,
        "p99": 202.5,
        "errorRate": 0.0019
      },
      {
        "t": 90,
        "vus": 100,
        "rps": 1430.0,
        "p50": 31.9,
        "p95": 111.8,
        "p99": 198.2,
        "errorRate": 0.0017
      },
      {
        "t": 100,
        "vus": 85,
        "rps": 1260.0,
        "p50": 30.8,
        "p95": 104.5,
        "p99": 186.4,
        "errorRate": 0.0015
      },
      {
        "t": 110,
        "vus": 45,
        "rps": 768.0,
        "p50": 26.9,
        "p95": 81.2,
        "p99": 152.0,
        "errorRate": 0.001
      },
      {
        "t": 120,
        "vus": 10,
        "rps": 258.0,
        "p50": 23.1,
        "p95": 65.4,
        "p99": 122.0,
        "errorRate": 0.0005
      }
    ],
    "endpoints": [
      {
        "name": "Account Balance Read",
        "method": "GET",
        "path": "/api/v1/accounts/{id}",
        "requests": 70416,
        "rps": 586.8,
        "errorRate": 0.0006,
        "p50": 12.6,
        "p95": 28.1,
        "p99": 51.4,
        "max": 109.0
      },
      {
        "name": "Ledger Transfer Write",
        "method": "POST",
        "path": "/api/v1/ledger/transfers",
        "requests": 42250,
        "rps": 352.08,
        "errorRate": 0.0039,
        "p50": 64.2,
        "p95": 188.2,
        "p99": 324.5,
        "max": 442.0
      },
      {
        "name": "GraphQL Account Overview",
        "method": "GRAPHQL",
        "path": "/graphql",
        "requests": 28166,
        "rps": 234.72,
        "errorRate": 0.0014,
        "p50": 38.4,
        "p95": 92.6,
        "p99": 165.0,
        "max": 289.0
      },
      {
        "name": "Fraud Risk Scoring",
        "method": "POST",
        "path": "/api/v1/fraud/score",
        "requests": 15648,
        "rps": 130.4,
        "errorRate": 0.002,
        "p50": 44.1,
        "p95": 107.8,
        "p99": 192.6,
        "max": 344.0
      }
    ]
  },
  "candidateRegression": {
    "$schema": "../schema/perf-result.schema.json",
    "schemaVersion": "1.0.0",
    "testType": "regression",
    "metadata": {
      "tool": "k6",
      "toolVersion": "0.55.0",
      "runId": "run-candidate-v2.2.0-regressed",
      "label": "v2.2.0 Regressed Demo (BREACH \u2014 HikariCP-10 + unindexed query)",
      "target": "http://localhost:8080",
      "environment": "staging",
      "commit": "9c31b0e",
      "timestamp": "2026-12-22T17:10:00Z",
      "notes": "Synthetic regression demo: HikariCP pool lowered to 10 without bulkhead shedding plus missing composite index on ledger_entries."
    },
    "summary": {
      "totalRequests": 112680,
      "rps": 939.0,
      "errorRate": 0.0284,
      "apdex": 0.742,
      "durationSec": 120,
      "peakVus": 100,
      "latencyMs": {
        "min": 6.4,
        "avg": 94.8,
        "p50": 62.3,
        "p90": 158.6,
        "p95": 194.2,
        "p99": 468.5,
        "max": 1284.0
      }
    },
    "thresholds": [
      {
        "metric": "http_req_failed",
        "condition": "rate<0.01",
        "value": 0.0284,
        "unit": "ratio",
        "passed": false
      },
      {
        "metric": "http_req_duration",
        "condition": "p(95)<200",
        "value": 194.2,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(99)<450",
        "value": 468.5,
        "unit": "ms",
        "passed": false
      },
      {
        "metric": "nexuspay_ap_balance_duration_ms",
        "condition": "p(95)<150",
        "value": 44.8,
        "unit": "ms",
        "passed": true
      },
      {
        "metric": "nexuspay_cp_transfer_duration_ms",
        "condition": "p(95)<500",
        "value": 512.4,
        "unit": "ms",
        "passed": false
      }
    ],
    "timeSeries": [
      {
        "t": 0,
        "vus": 10,
        "rps": 198.0,
        "p50": 27.5,
        "p95": 78.2,
        "p99": 152.0,
        "errorRate": 0.002
      },
      {
        "t": 10,
        "vus": 35,
        "rps": 540.0,
        "p50": 38.2,
        "p95": 116.4,
        "p99": 248.0,
        "errorRate": 0.0075
      },
      {
        "t": 20,
        "vus": 65,
        "rps": 815.0,
        "p50": 54.0,
        "p95": 168.0,
        "p99": 390.2,
        "errorRate": 0.0185
      },
      {
        "t": 30,
        "vus": 90,
        "rps": 962.0,
        "p50": 68.4,
        "p95": 206.5,
        "p99": 496.0,
        "errorRate": 0.0312
      },
      {
        "t": 40,
        "vus": 100,
        "rps": 988.0,
        "p50": 72.1,
        "p95": 218.4,
        "p99": 532.4,
        "errorRate": 0.0384
      },
      {
        "t": 50,
        "vus": 100,
        "rps": 976.0,
        "p50": 74.6,
        "p95": 224.0,
        "p99": 554.0,
        "errorRate": 0.041
      },
      {
        "t": 60,
        "vus": 100,
        "rps": 965.0,
        "p50": 71.8,
        "p95": 216.2,
        "p99": 528.8,
        "errorRate": 0.0376
      },
      {
        "t": 70,
        "vus": 100,
        "rps": 972.0,
        "p50": 70.2,
        "p95": 210.5,
        "p99": 510.2,
        "errorRate": 0.0355
      },
      {
        "t": 80,
        "vus": 100,
        "rps": 980.0,
        "p50": 69.5,
        "p95": 207.8,
        "p99": 498.6,
        "errorRate": 0.0342
      },
      {
        "t": 90,
        "vus": 100,
        "rps": 974.0,
        "p50": 68.0,
        "p95": 204.2,
        "p99": 492.0,
        "errorRate": 0.033
      },
      {
        "t": 100,
        "vus": 85,
        "rps": 864.0,
        "p50": 60.4,
        "p95": 182.6,
        "p99": 420.5,
        "errorRate": 0.0244
      },
      {
        "t": 110,
        "vus": 45,
        "rps": 562.0,
        "p50": 42.1,
        "p95": 124.8,
        "p99": 268.0,
        "errorRate": 0.011
      },
      {
        "t": 120,
        "vus": 10,
        "rps": 208.0,
        "p50": 29.0,
        "p95": 82.0,
        "p99": 158.4,
        "errorRate": 0.0028
      }
    ],
    "endpoints": [
      {
        "name": "Account Balance Read",
        "method": "GET",
        "path": "/api/v1/accounts/{id}",
        "requests": 50706,
        "rps": 422.55,
        "errorRate": 0.0038,
        "p50": 18.9,
        "p95": 44.8,
        "p99": 92.4,
        "max": 218.0
      },
      {
        "name": "Ledger Transfer Write",
        "method": "POST",
        "path": "/api/v1/ledger/transfers",
        "requests": 30424,
        "rps": 253.53,
        "errorRate": 0.0815,
        "p50": 168.4,
        "p95": 512.4,
        "p99": 948.0,
        "max": 1284.0
      },
      {
        "name": "GraphQL Account Overview",
        "method": "GRAPHQL",
        "path": "/graphql",
        "requests": 20282,
        "rps": 169.02,
        "errorRate": 0.0182,
        "p50": 68.2,
        "p95": 164.8,
        "p99": 342.0,
        "max": 712.0
      },
      {
        "name": "Fraud Risk Scoring",
        "method": "POST",
        "path": "/api/v1/fraud/score",
        "requests": 11268,
        "rps": 93.9,
        "errorRate": 0.0145,
        "p50": 62.5,
        "p95": 152.0,
        "p99": 298.4,
        "max": 584.0
      }
    ]
  },
  "stressRun": {
    "$schema": "../schema/perf-result.schema.json",
    "schemaVersion": "1.0.0",
    "testType": "stress",
    "metadata": {
      "tool": "k6",
      "toolVersion": "0.55.0",
      "runId": "run-stress-v2.2.0",
      "label": "v2.2.0 Stress Ramp (Saturation Knee & Breakpoint)",
      "target": "http://localhost:8080",
      "environment": "staging",
      "commit": "f82a41c",
      "timestamp": "2026-12-22T17:02:00Z",
      "notes": "Stepped ramp 20 -> 600 VUs. Saturation knee at ~280 VUs (1,510 RPS) where HikariCP-20 queue builds; breakpoint at ~420 VUs (p99 > 900ms, error rate > 5%)."
    },
    "summary": {
      "totalRequests": 224800,
      "rps": 1248.9,
      "errorRate": 0.0365,
      "apdex": 0.718,
      "durationSec": 180,
      "peakVus": 600,
      "latencyMs": {
        "min": 4.4,
        "avg": 118.2,
        "p50": 72.4,
        "p90": 310.5,
        "p95": 542.8,
        "p99": 1184.0,
        "max": 2840.0
      }
    },
    "thresholds": [
      {
        "metric": "http_req_failed",
        "condition": "rate<0.05",
        "value": 0.0365,
        "unit": "ratio",
        "passed": true
      },
      {
        "metric": "http_req_duration",
        "condition": "p(95)<500",
        "value": 542.8,
        "unit": "ms",
        "passed": false
      },
      {
        "metric": "http_req_duration",
        "condition": "p(99)<1000",
        "value": 1184.0,
        "unit": "ms",
        "passed": false
      }
    ],
    "timeSeries": [
      {
        "t": 0,
        "vus": 20,
        "rps": 280.0,
        "p50": 18.4,
        "p95": 42.0,
        "p99": 74.0,
        "errorRate": 0.0002
      },
      {
        "t": 15,
        "vus": 60,
        "rps": 615.0,
        "p50": 24.2,
        "p95": 64.5,
        "p99": 118.0,
        "errorRate": 0.0008
      },
      {
        "t": 30,
        "vus": 100,
        "rps": 945.0,
        "p50": 32.0,
        "p95": 98.0,
        "p99": 184.0,
        "errorRate": 0.0016
      },
      {
        "t": 45,
        "vus": 150,
        "rps": 1190.0,
        "p50": 41.5,
        "p95": 134.0,
        "p99": 252.0,
        "errorRate": 0.0029
      },
      {
        "t": 60,
        "vus": 210,
        "rps": 1385.0,
        "p50": 54.0,
        "p95": 176.5,
        "p99": 326.0,
        "errorRate": 0.0048
      },
      {
        "t": 75,
        "vus": 280,
        "rps": 1510.0,
        "p50": 71.2,
        "p95": 248.0,
        "p99": 462.0,
        "errorRate": 0.0092
      },
      {
        "t": 90,
        "vus": 340,
        "rps": 1542.0,
        "p50": 104.8,
        "p95": 384.0,
        "p99": 688.0,
        "errorRate": 0.021
      },
      {
        "t": 105,
        "vus": 420,
        "rps": 1528.0,
        "p50": 158.4,
        "p95": 586.0,
        "p99": 968.0,
        "errorRate": 0.052
      },
      {
        "t": 120,
        "vus": 500,
        "rps": 1460.0,
        "p50": 236.0,
        "p95": 842.0,
        "p99": 1420.0,
        "errorRate": 0.094
      },
      {
        "t": 135,
        "vus": 560,
        "rps": 1345.0,
        "p50": 322.0,
        "p95": 1140.0,
        "p99": 1980.0,
        "errorRate": 0.148
      },
      {
        "t": 150,
        "vus": 600,
        "rps": 1210.0,
        "p50": 418.0,
        "p95": 1480.0,
        "p99": 2540.0,
        "errorRate": 0.214
      },
      {
        "t": 165,
        "vus": 300,
        "rps": 1420.0,
        "p50": 92.4,
        "p95": 310.0,
        "p99": 584.0,
        "errorRate": 0.019
      },
      {
        "t": 180,
        "vus": 40,
        "rps": 410.0,
        "p50": 24.0,
        "p95": 68.0,
        "p99": 124.0,
        "errorRate": 0.001
      }
    ],
    "endpoints": [
      {
        "name": "Account Balance Read",
        "method": "GET",
        "path": "/api/v1/accounts/{id}",
        "requests": 146120,
        "rps": 811.78,
        "errorRate": 0.0124,
        "p50": 28.4,
        "p95": 142.0,
        "p99": 388.0,
        "max": 920.0
      },
      {
        "name": "Ledger Transfer Write",
        "method": "POST",
        "path": "/api/v1/ledger/transfers",
        "requests": 78680,
        "rps": 437.11,
        "errorRate": 0.0812,
        "p50": 184.0,
        "p95": 982.0,
        "p99": 2140.0,
        "max": 2840.0
      }
    ],
    "stress": {
      "kneeVus": 280,
      "kneeRps": 1510.0,
      "breakpointVus": 420,
      "breakpointRps": 1528.0,
      "bottleneck": "HikariCP-20 acquisition queue on ledger-service primary PostgreSQL writer (mitigate with Resilience4j @Bulkhead + read replica offload)."
    }
  }
};
