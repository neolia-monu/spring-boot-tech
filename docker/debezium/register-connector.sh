#!/bin/sh
set -eu

CONNECT_URL="${DEBEZIUM_CONNECT_URL:-http://debezium-connect:8083}"
CONNECTOR_FILE="${DEBEZIUM_CONNECTOR_FILE:-/debezium/ledger-outbox-connector.json}"
CONNECTOR_NAME="${DEBEZIUM_CONNECTOR_NAME:-nexuspay-ledger-outbox-connector}"

echo "Waiting for Debezium Kafka Connect at ${CONNECT_URL}..."
until curl -sf "${CONNECT_URL}/connectors" >/dev/null 2>&1; do
    sleep 2
done

STATUS_CODE="$(curl -s -o /dev/null -w '%{http_code}' "${CONNECT_URL}/connectors/${CONNECTOR_NAME}")"
if [ "${STATUS_CODE}" = "200" ]; then
    echo "Connector ${CONNECTOR_NAME} is already registered."
    exit 0
fi

echo "Registering Debezium connector ${CONNECTOR_NAME} from ${CONNECTOR_FILE}..."
curl -sfS -X POST \
    -H "Content-Type: application/json" \
    --data @"${CONNECTOR_FILE}" \
    "${CONNECT_URL}/connectors"
echo ""
echo "Connector ${CONNECTOR_NAME} registered successfully."
