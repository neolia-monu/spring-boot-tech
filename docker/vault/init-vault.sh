#!/bin/sh
set -eu

export VAULT_ADDR="${VAULT_ADDR:-http://vault:8200}"
export VAULT_TOKEN="${VAULT_TOKEN:-nexuspay-dev-token}"

echo "Waiting for Vault at ${VAULT_ADDR}..."
until vault status >/dev/null 2>&1; do
    sleep 1
done

echo "Seeding NexusPay KV v2 secrets (DEV ONLY)..."
vault kv put secret/application \
    nexuspay.environment="local-docker" \
    nexuspay.observability.enabled="true"

vault kv put secret/config-server \
    nexuspay.vault.health-check="ok"

vault kv put secret/auth-service \
    nexuspay.security.jwt-kid="nexuspay-dev-key-1" \
    nexuspay.ldap.admin-password="admin"

vault kv put secret/api-gateway \
    nexuspay.gateway.internal-header-secret="dev-gateway-secret"

vault kv put secret/ledger-service \
    spring.datasource.username="nexuspay" \
    spring.datasource.password="nexuspay"

vault kv put secret/account-query-service \
    spring.datasource.username="nexuspay" \
    spring.datasource.password="nexuspay"

vault kv put secret/settlement-batch-service \
    spring.datasource.username="nexuspay" \
    spring.datasource.password="nexuspay"

echo "Vault KV v2 seeding complete."
