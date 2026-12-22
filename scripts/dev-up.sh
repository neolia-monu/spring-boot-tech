#!/usr/bin/env bash
set -euo pipefail

# Starts the NexusPay local backing infrastructure (PostgreSQL Primary/Replica,
# Redis Master/Replica, Kafka KRaft, Consul, Vault, OpenLDAP, OTel, Jaeger,
# Prometheus, Grafana). Pass --cdc to also start Debezium Kafka Connect.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${ROOT_DIR}"

detect_compose() {
  if docker compose version >/dev/null 2>&1; then
    echo "docker compose"
  elif command -v docker-compose >/dev/null 2>&1; then
    echo "docker-compose"
  else
    echo "Error: neither 'docker compose' (v2) nor 'docker-compose' (v1) is installed." >&2
    exit 1
  fi
}

PROFILE_ARGS=()
MODE_LABEL="default"
for arg in "$@"; do
  case "${arg}" in
    --cdc)
      PROFILE_ARGS=(--profile cdc)
      MODE_LABEL="default + cdc (Debezium WAL outbox)"
      ;;
    -h|--help)
      echo "Usage: ./scripts/dev-up.sh [--cdc]"
      exit 0
      ;;
    *)
      echo "Unknown flag: ${arg}" >&2
      exit 1
      ;;
  esac
done

COMPOSE_CMD="$(detect_compose)"
echo "==> Using compose command: ${COMPOSE_CMD}"
echo "==> Validating docker-compose.yml (${MODE_LABEL})..."
# Use ${arr[@]+"${arr[@]}"} for macOS Bash 3.2 compatibility under set -u.
# shellcheck disable=SC2086
${COMPOSE_CMD} ${PROFILE_ARGS[@]+"${PROFILE_ARGS[@]}"} config --quiet

echo "==> Starting NexusPay infrastructure (${MODE_LABEL})..."
# shellcheck disable=SC2086
${COMPOSE_CMD} ${PROFILE_ARGS[@]+"${PROFILE_ARGS[@]}"} up -d

echo ""
echo "Key local UIs:"
echo "  Consul:      http://localhost:8500"
echo "  Vault:       http://localhost:8200  (dev token: nexuspay-dev-token)"
echo "  Kafka UI:    http://localhost:8090"
echo "  Jaeger UI:   http://localhost:16686"
echo "  Prometheus:  http://localhost:9090"
echo "  Grafana:     http://localhost:3000  (admin/admin)"
if [ "${#PROFILE_ARGS[@]}" -gt 0 ]; then
  echo "  Debezium:    http://localhost:8085/connectors  (export OUTBOX_MODE=cdc for ledger-service)"
fi
