## Summary

Closes #

## Changes
- 

## Checklist
- [ ] Follows strict TDD (`test(...)` commit precedes `feat(...)` commit)
- [ ] Targets Spring Boot 4.2.1 / Spring Cloud 2026.0.1 conventions:
  - [ ] Jackson 3 (`tools.jackson.databind.*`) — annotations in `com.fasterxml.jackson.annotation.*`
  - [ ] `@MockitoBean` / `@MockitoSpyBean` (no removed `@MockBean` / `@SpyBean`)
  - [ ] Testcontainers 2.x artifact IDs
- [ ] `mvn verify` passes locally (exit code 0)
- [ ] `docker-compose config` passes (if infra/compose touched)
- [ ] Documentation / ADRs updated if architectural behavior changed
