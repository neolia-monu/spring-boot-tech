# NexusPay Cross-Platform Developer Makefile (Linux / macOS / Git Bash)
MVNW := ./mvnw
DOCKER_COMPOSE := $(shell if docker compose version >/dev/null 2>&1; then echo "docker compose"; else echo "docker-compose"; fi)
HELM_CHART := deploy/helm/nexuspay

TF_DIR := deploy/terraform
TF_IMAGE := hashicorp/terraform:1.10

.PHONY: help verify test infra-up infra-cdc-up infra-down chaos-demo bench perf-dashboard helm-lint tf-validate deploy-cloud project-board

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

perf-dashboard: ## Serve the static performance dashboard locally (http://localhost:8099)
	@if [ -d perf/dashboard ]; then \
		echo "Serving perf/dashboard at http://localhost:8099"; \
		python3 -m http.server 8099 --directory perf/dashboard; \
	else \
		echo "perf/dashboard not found in this branch."; \
		exit 1; \
	fi

helm-lint: ## Lint and template-render Helm chart (dev + prod profiles)
	helm lint $(HELM_CHART)
	helm template nexuspay $(HELM_CHART) -f $(HELM_CHART)/values-dev.yaml >/dev/null
	helm template nexuspay $(HELM_CHART) -f $(HELM_CHART)/values-prod.yaml >/dev/null
	@echo "Helm lint and template checks passed."

tf-validate: ## Format-check and validate root, AWS, and GCP Terraform stacks
	@if command -v terraform >/dev/null 2>&1; then \
		terraform -chdir=$(TF_DIR) fmt -check -recursive && \
		for dir in $(TF_DIR) $(TF_DIR)/aws $(TF_DIR)/gcp; do \
			echo "==> Validating $$dir"; \
			terraform -chdir="$$dir" init -backend=false -input=false && \
			terraform -chdir="$$dir" validate; \
		done; \
	else \
		docker run --rm -v "$(CURDIR)/$(TF_DIR):/workspace" -w /workspace $(TF_IMAGE) fmt -check -recursive && \
		for dir in /workspace /workspace/aws /workspace/gcp; do \
			echo "==> Validating $$dir (Docker)"; \
			docker run --rm -v "$(CURDIR)/$(TF_DIR):/workspace" -w "$$dir" $(TF_IMAGE) init -backend=false -input=false && \
			docker run --rm -v "$(CURDIR)/$(TF_DIR):/workspace" -w "$$dir" $(TF_IMAGE) validate; \
		done; \
	fi

deploy-cloud: ## Launch interactive AWS / GCP Free-Tier Terraform deploy chooser
	./scripts/deploy-cloud.sh

project-board: ## Idempotently populate the GitHub Projects V2 Kanban board
	./scripts/setup-github-project.sh
