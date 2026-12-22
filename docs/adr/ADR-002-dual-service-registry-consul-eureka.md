# ADR-002: Dual Service Registry — HashiCorp Consul (Primary) + Netflix Eureka (Reference)

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
Service discovery embodies a classic CAP trade-off:
- **HashiCorp Consul** uses Raft consensus (**CP**), provides native KV configuration, DNS/HTTP health checks, and service mesh readiness.
- **Netflix Eureka** uses peer-to-peer replication with self-preservation (**AP**), favoring availability of possibly stale instance lists during network partitions.

## Decision
- Use **HashiCorp Consul (`8500`)** as the **primary service registry** for NexusPay services (`spring-cloud-starter-consul-discovery`).
- Maintain `discovery-server` (**Netflix Eureka Server, `8761`**) in standalone mode as a **reference dual-registry module** demonstrating portability and contrasting CP vs AP registry behavior.

## Consequences
- Positive: Teams can evaluate both registries in one cohesive repository; Consul handles active discovery and health checks.
- Negative: Slightly higher repository surface area, clearly isolated inside `discovery-server`.
