# NexusPay Cross-Platform Developer Makefile (Linux / macOS / Git Bash)
MVNW := ./mvnw
DOCKER_COMPOSE := $(shell if docker compose version >/dev/null 2>&1; then echo "docker compose"; else echo "docker-compose"; fi)
HELM_CHART := deploy/helm/nexuspay

.PHONY: help verify test infra-up infra-cdc-up infra-down chaos-demo bench helm-lint project-board

help: ## Show available Make targets
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | sort | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

verify: ## Run full reactor build, unit tests, and Testcontainers ITs
	$(MVNW) -B verify

test: ## Run unit tests only (skip Testcontainers ITs)
	$(MVNW) -B test

infra-up: ## Validate and start core local backing services
	./scripts/dev-up.sh

infra-cdc-up: ## Validate and start local backing services + Debezium CDC profile
	./scripts/dev-up.sh --cdc

infra-down: ## Stop local backing services (incl. CDC profile)
	./scripts/dev-down.sh

chaos-demo: ## Inspect Chaos Monkey status (override SERVICE=..., MODE=...)
	./scripts/chaos-demo.sh $(or $(SERVICE),settlement-batch-service) $(or $(MODE),status)

bench: ## Run Java 21 Virtual Threads vs Platform Pool benchmark
	./perf/run-benchmark.sh

helm-lint: ## Lint and template-render Helm chart (dev + prod profiles)
	helm lint $(HELM_CHART)
	helm template nexuspay $(HELM_CHART) -f $(HELM_CHART)/values-dev.yaml >/dev/null
	helm template nexuspay $(HELM_CHART) -f $(HELM_CHART)/values-prod.yaml >/dev/null
	@echo "Helm lint and template checks passed."

project-board: ## Idempotently populate the GitHub Projects V2 Kanban board
	./scripts/setup-github-project.sh
