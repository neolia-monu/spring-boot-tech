# ADR-001: Spring Boot 4.2.1, Spring Cloud 2026.0.1 & Jackson 3 Baseline

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
NexusPay is a greenfield reference architecture for modern enterprise Java microservices. We want long-term relevance, clean modular starter boundaries, and realistic handling of current major-version migrations.

## Decision
Standardize all modules on:
- **Java 21 LTS**
- **Spring Boot `4.2.1`** (`spring-boot-starter-parent`)
- **Spring Cloud `2026.0.1` (Paddington)** (`spring-cloud-dependencies`)
- **Jackson 3** (`tools.jackson.databind.*`, keeping `com.fasterxml.jackson.annotation.*`)
- **Spring Boot 4 modular test starters** (e.g., `spring-boot-starter-webmvc-test`) and `@MockitoBean` / `@MockitoSpyBean`
- **Testcontainers 2.x** renamed artifacts (`testcontainers-postgresql`, `testcontainers-kafka`, `testcontainers-vault`, `testcontainers-consul`, `testcontainers-ldap`)

## Consequences
- Positive: Zero legacy Boot 2/3 or removed APIs (`@MockBean`, Sleuth, Jackson 2 databind drift).
- Negative: Contributors must watch out for Jackson 3 package imports and modular starter pairings.
