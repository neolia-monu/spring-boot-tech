# ADR-006: Zero-Trust Security with OpenLDAP, OAuth2/JWT & HashiCorp Vault

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
Hardcoded secrets, shared credentials, and implicit network trust between microservices are unsuitable for financial workloads (and violate 12-Factor Factor III).

## Decision
- **Identity Directory**: OpenLDAP (`dc=nexuspay,dc=io`) stores users, groups, and roles.
- **Token Issuance**: `auth-service` acts as a Spring OAuth2 Authorization Server issuing short-lived signed JWTs with role claims and exposing a JWKS endpoint.
- **Resource Verification**: `api-gateway` and backend services validate JWT signatures independently (zero-trust).
- **Secrets Management**: HashiCorp Vault (KV v2) stores service credentials and signing secrets; `config-server` and services integrate via `spring-cloud-starter-vault-config`.

## Consequences
- Positive: Strict separation of secrets from code; defense in depth at both edge and service layers.
- Negative: Higher local infrastructure footprint, mitigated by automated Vault KV seeding and OpenLDAP LDIF bootstrap in `docker-compose.yml`.
