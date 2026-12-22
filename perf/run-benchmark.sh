#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

echo "==> Running Java 21 Virtual Threads Benchmark"
java "${ROOT_DIR}/perf/VirtualThreadsBench.java"

if command -v k6 >/dev/null 2>&1 && [[ "${RUN_K6:-false}" == "true" ]]; then
  echo ""
  echo "==> Running k6 load test against ${BASE_URL:-http://localhost:8080}"
  k6 run \
    -e "BASE_URL=${BASE_URL:-http://localhost:8080}" \
    -e "JWT_TOKEN=${JWT_TOKEN:-}" \
    "${ROOT_DIR}/perf/k6/ledger-and-query-benchmark.js"
else
  echo ""
  echo "(Skipping k6 load test. Set RUN_K6=true with k6 installed to run against a live stack.)"
fi
