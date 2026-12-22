#!/usr/bin/env bash
set -euo pipefail

# Stops the NexusPay local backing infrastructure (including cdc profile containers).
# Pass --volumes to also remove persistent Docker volumes.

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

DOWN_ARGS=()
for arg in "$@"; do
  case "${arg}" in
    --volumes|-v)
      DOWN_ARGS=(-v)
      ;;
    -h|--help)
      echo "Usage: ./scripts/dev-down.sh [--volumes]"
      exit 0
      ;;
    *)
      echo "Unknown flag: ${arg}" >&2
      exit 1
      ;;
  esac
done

COMPOSE_CMD="$(detect_compose)"
echo "==> Stopping NexusPay infrastructure using: ${COMPOSE_CMD}"
# Use ${arr[@]+"${arr[@]}"} for macOS Bash 3.2 compatibility under set -u.
# shellcheck disable=SC2086
${COMPOSE_CMD} --profile cdc down ${DOWN_ARGS[@]+"${DOWN_ARGS[@]}"}
