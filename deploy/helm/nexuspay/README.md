# NexusPay Helm Chart & Istio Service Mesh

Umbrella Helm v3 chart deploying all **10 runnable NexusPay Spring Boot 4 microservices** with non-root security contexts, Actuator startup/readiness/liveness probes, graceful shutdown (`terminationGracePeriodSeconds: 30`), HPA, PDB, and optional **Istio Service Mesh** manifests (`Gateway`, `VirtualService` 90/10 canary split with retries/timeouts, `DestinationRule` with `ISTIO_MUTUAL` & outlier detection, `PeerAuthentication` `STRICT` mTLS).

## Deployed Services

| Service | HTTP Port | gRPC Port | Role |
| ------- | --------- | --------- | ---- |
| `config-server` | `8888` | — | Centralized config + Vault KV v2 |
| `discovery-server` | `8761` | — | Netflix Eureka reference registry (AP) |
| `auth-service` | `9000` | — | OpenLDAP + OAuth2/RS256 JWT issuer |
| `api-gateway` | `8080` | — | Reactive WebFlux edge gateway |
| `ledger-service` | `8081` | `9091` | CP double-entry ledger + Outbox/CDC + gRPC server |
| `account-query-service` | `8082` | — | AP CQRS read model + Redis cache-aside |
| `settlement-batch-service` | `8083` | — | Spring Batch 6 settlement reconciliation |
| `graphql-gateway` | `8084` | — | Apollo Federation v2 GraphQL gateway |
| `fraud-scoring-service` | `8085` | — | Spring AI fraud scoring sidecar |
| `saga-orchestrator-service` | `8086` | — | Cross-border distributed saga orchestrator |

## Usage

```bash
# Validate chart syntax and render templates
helm lint deploy/helm/nexuspay
helm template nexuspay deploy/helm/nexuspay -f deploy/helm/nexuspay/values-dev.yaml
helm template nexuspay deploy/helm/nexuspay -f deploy/helm/nexuspay/values-prod.yaml

# Install or upgrade (dev)
helm upgrade --install nexuspay deploy/helm/nexuspay \
  --namespace nexuspay-dev --create-namespace \
  -f deploy/helm/nexuspay/values-dev.yaml

# Install or upgrade (prod with Istio STRICT mTLS + 90/10 canary)
helm upgrade --install nexuspay deploy/helm/nexuspay \
  --namespace nexuspay-prod --create-namespace \
  -f deploy/helm/nexuspay/values-prod.yaml
```

> **Note:** Create the Kubernetes `Secret` named by `global.existingSecretName` (default `nexuspay-secrets`) with keys `POSTGRES_USER`, `POSTGRES_PASSWORD`, and `VAULT_TOKEN` before deploying to a live cluster. Never commit real secrets to Helm values files.
