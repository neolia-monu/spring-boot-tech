# Contributing to NexusPay

Thank you for your interest in contributing to **NexusPay**! Every contribution—from bug reports and docs to new microservices and future roadmap features—is welcome.

## Development Workflow

1. **Pick an Issue**: Browse open issues (look for `good-first-issue` or `help-wanted` labels for newcomer-friendly work).
2. **Fork & Branch**: Create a feature branch from `main` using Conventional Commit prefixes:
   - `feat/<short-name>`
   - `fix/<short-name>`
   - `docs/<short-name>`
   - `chore/<short-name>`
3. **Follow Strict TDD**:
   - Commit failing tests FIRST (`test(<module>): ...`).
   - Commit minimal implementation SECOND (`feat(<module>): ...`).
   - Refactor cleanly while keeping tests green.
4. **Verify Locally**:
   - Java 21, Maven 3.9+, Docker (running for Testcontainers integration tests).
   - Run `mvn verify` (full reactor or affected modules) and `docker-compose config`.
   - Spring Boot 4.2.1 rules:
     - Use Jackson 3 (`tools.jackson.databind.*`) — annotations remain `com.fasterxml.jackson.annotation.*`.
     - Use `@MockitoBean` / `@MockitoSpyBean` (never removed `@MockBean` / `@SpyBean`).
     - Use Testcontainers 2.x artifact IDs (`testcontainers-postgresql`, `testcontainers-kafka`, etc.).
5. **Open a Pull Request**:
   - Fill out `.github/PULL_REQUEST_TEMPLATE.md` and link the related issue (e.g. `Closes #12`).

## Commit Convention

We use [Conventional Commits](https://www.conventionalcommits.org/):

- `test(scope): ...` — failing/updated unit or integration tests
- `feat(scope): ...` — new functionality
- `fix(scope): ...` — bug fix
- `docs(scope): ...` — documentation or ADR updates
- `chore(scope): ...` — build, CI, dependency, or repo maintenance

## Code of Conduct

By participating, you agree to abide by our [Code of Conduct](CODE_OF_CONDUCT.md).
