#!/usr/bin/env bash
set -euo pipefail

# Toggles Chaos Monkey 4.0.0 assaults across NexusPay services and inspects
# circuit breaker health and Prometheus metrics.
#
# Usage:
#   ./scripts/chaos-demo.sh [SERVICE] [MODE] [LEVEL] [LATENCY_MIN_MS] [LATENCY_MAX_MS]
#
# SERVICE: ledger-service | account-query-service | settlement-batch-service | saga-orchestrator-service | all
# MODE:    status | enable-exceptions | enable-latency | disable | observe

SERVICE="${1:-settlement-batch-service}"
MODE="${2:-status}"
LEVEL="${3:-1}"
LATENCY_MIN_MS="${4:-1000}"
LATENCY_MAX_MS="${5:-3000}"

service_url() {
  case "$1" in
    ledger-service) echo "http://localhost:8081" ;;
    account-query-service) echo "http://localhost:8082" ;;
    settlement-batch-service) echo "http://localhost:8083" ;;
    saga-orchestrator-service) echo "http://localhost:8086" ;;
    *)
      echo "Unknown service: $1" >&2
      echo "Valid services: ledger-service, account-query-service, settlement-batch-service, saga-orchestrator-service, all" >&2
      exit 1
      ;;
  esac
}

case "${MODE}" in
  status|enable-exceptions|enable-latency|disable|observe) ;;
  *)
    echo "Unknown mode: ${MODE}" >&2
    echo "Valid modes: status, enable-exceptions, enable-latency, disable, observe" >&2
    exit 1
    ;;
esac

if ! command -v curl >/dev/null 2>&1; then
  echo "Error: curl is required." >&2
  exit 1
fi

if [ "${SERVICE}" = "all" ]; then
  TARGETS="ledger-service account-query-service settlement-batch-service saga-orchestrator-service"
else
  TARGETS="${SERVICE}"
fi

for svc in ${TARGETS}; do
  BASE_URL="$(service_url "${svc}")"
  printf "\n=== %s (%s) [%s] ===\n" "${svc}" "${BASE_URL}" "${MODE}"

  case "${MODE}" in
    status)
      echo -n "Status:   "
      curl -sf --max-time 10 "${BASE_URL}/actuator/chaosmonkey/status" || echo "(unreachable)"
      echo ""
      echo -n "Assaults: "
      curl -sf --max-time 10 "${BASE_URL}/actuator/chaosmonkey/assaults" || echo "(unreachable)"
      echo ""
      ;;

    enable-exceptions)
      curl -sf --max-time 10 -X POST "${BASE_URL}/actuator/chaosmonkey/enable" >/dev/null || {
        echo "Warning: failed to enable Chaos Monkey on ${svc}" >&2
        continue
      }
      PAYLOAD="{\"level\":${LEVEL},\"exceptionsActive\":true,\"latencyActive\":false,\"killApplicationActive\":false}"
      RESP="$(curl -sf --max-time 10 -X POST -H "Content-Type: application/json" -d "${PAYLOAD}" "${BASE_URL}/actuator/chaosmonkey/assaults" || true)"
      echo "Exception assault ENABLED (level=${LEVEL}): ${RESP}"
      ;;

    enable-latency)
      curl -sf --max-time 10 -X POST "${BASE_URL}/actuator/chaosmonkey/enable" >/dev/null || {
        echo "Warning: failed to enable Chaos Monkey on ${svc}" >&2
        continue
      }
      PAYLOAD="{\"level\":${LEVEL},\"exceptionsActive\":false,\"latencyActive\":true,\"latencyRangeStart\":${LATENCY_MIN_MS},\"latencyRangeEnd\":${LATENCY_MAX_MS},\"killApplicationActive\":false}"
      curl -sf --max-time 10 -X POST -H "Content-Type: application/json" -d "${PAYLOAD}" "${BASE_URL}/actuator/chaosmonkey/assaults" >/dev/null || true
      echo "Latency assault ENABLED (${LATENCY_MIN_MS}-${LATENCY_MAX_MS}ms, level=${LEVEL})"
      ;;

    disable)
      PAYLOAD="{\"level\":${LEVEL},\"exceptionsActive\":false,\"latencyActive\":false,\"killApplicationActive\":false}"
      curl -sf --max-time 10 -X POST -H "Content-Type: application/json" -d "${PAYLOAD}" "${BASE_URL}/actuator/chaosmonkey/assaults" >/dev/null || true
      curl -sf --max-time 10 -X POST "${BASE_URL}/actuator/chaosmonkey/disable" >/dev/null || true
      echo "Chaos Monkey assaults DISABLED"
      ;;

    observe)
      echo "Health:"
      curl -sf --max-time 10 "${BASE_URL}/actuator/health" || echo "(unreachable)"
      echo ""
      echo "Prometheus Resilience / Chaos metrics (first 20 lines):"
      PROM="$(curl -sf --max-time 10 "${BASE_URL}/actuator/prometheus" || true)"
      if [ -n "${PROM}" ]; then
        printf "%s\n" "${PROM}" | grep -E "^(resilience4j_circuitbreaker_|chaosmonkey_)" | head -n 20 || \
          echo "  (no resilience4j_circuitbreaker_* or chaosmonkey_* metrics found yet)"
      else
        echo "  (failed to scrape ${BASE_URL}/actuator/prometheus)"
      fi
      ;;
  esac
done
