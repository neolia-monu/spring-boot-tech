## Summary

Closes #

## Changes
-

## Checklist
- [ ] Follows strict TDD (`test(...)` commit precedes `feat(...)` commit)
- [ ] Targets Spring Boot 4.2.1 / Spring Cloud 2026.0.1 conventions:
  - [ ] Jackson 3 (`tools.jackson.databind.*`) — annotations in `com.fasterxml.jackson.annotation.*`
  - [ ] `@MockitoBean` / `@MockitoSpyBean` (no removed `@MockBean` / `@SpyBean`)
  - [ ] Testcontainers `2.0.5` renamed artifact IDs
- [ ] `./mvnw -B verify` (or `.\mvnw.cmd -B verify`) passes locally (exit code 0)
- [ ] `docker compose config --quiet` (default + `--profile cdc`) passes (if infra/compose touched)
- [ ] `bash -n` passes on any modified `*.sh` scripts (LF line endings)
- [ ] `helm lint deploy/helm/nexuspay` passes (if `deploy/` touched)
- [ ] Twelve-Factor audit / documentation / ADRs updated if architectural behavior changed
