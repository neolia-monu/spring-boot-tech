# ADR-010: Multi-Cloud Free-Tier Terraform Abstraction & Internal-Only SRE Status Monitor Boundary

- **Status**: Accepted
- **Date**: 2026-12-22
- **Extends**: [ADR-006: Vault & LDAP Zero-Trust Security](ADR-006-vault-and-ldap-zero-trust-security.md), [ADR-009: Spring AI Fraud Scoring Sidecar & Distributed Cross-Border Saga Orchestration](ADR-009-spring-ai-fraud-and-saga-orchestration.md)

## Context
As NexusPay evolves toward `v2.3.0`, learners and evaluators need a reproducible, **near-zero-cost** way to deploy the platform onto **their choice of cloud provider (AWS or GCP)** without rewriting infrastructure code or accidentally provisioning expensive managed services (such as NAT Gateways, Multi-AZ RDS, oversized VMs, or unbounded container registries).

Simultaneously, NexusPay is introducing an internal SRE console (`status-monitor-service`, port `8095`) alongside Grafana (`3000`). Exposing operational health consoles, topology maps, or circuit-breaker controls directly on the public internet widens the attack surface and violates zero-trust edge boundaries.

## Decision

### 1. Multi-Cloud Free-Tier Terraform Selector (`deploy/terraform/`)
- **Single-variable root selector**: `deploy/terraform/` exposes `variable "cloud_provider"` (validated strictly to `["aws", "gcp"]`) and conditionally instantiates either `module.aws_free_tier` or `module.gcp_free_tier`, returning a **unified output contract**:
  - `selected_cloud`
  - `gateway_url`
  - `grafana_url`
  - `internal_status_monitor_tunnel_command`
  - `ssh_command`
  - `cost_guardrail_notes`
- **Standalone stacks preserved**: `deploy/terraform/aws/` and `deploy/terraform/gcp/` wrap the exact same reusable modules (`deploy/terraform/modules/aws-free-tier/` and `deploy/terraform/modules/gcp-free-tier/`) for teams that only want a single provider lock file and state.
- **Hard-enforced Free-Tier guardrails**:
  - **AWS (`aws-free-tier`)**: restricts EC2 to `t2.micro` / `t3.micro` (8–30 GB EBS), optional RDS PostgreSQL to `db.t3.micro` / `db.t4g.micro` (20 GB `gp2`, Single-AZ, private subnets), omits paid NAT Gateways (`~$32/mo`), uses `random_password` instead of paid AWS Secrets Manager, caps ECR to the last 3 images, caps CloudWatch Logs retention at 7 days, and provisions a `$5/mo` `aws_budgets_budget` guardrail when `budget_alert_email` is supplied.
  - **GCP (`gcp-free-tier`)**: restricts `e2-micro` to Always-Free US regions (`us-central1`, `us-east1`, `us-west1`), caps boot disks to `30 GB` `pd-standard`, sets Artifact Registry cleanup to keep 3 newest versions, caps Secret Manager placeholders at `<= 6` active versions, and keeps optional Cloud Run v2 scale-to-zero (`max_instance_count = 1`, disabled by default).
- **Zero-host-prereq DX & CI verification**: `scripts/deploy-cloud.sh` (Bash 3.2 safe) and `scripts/deploy-cloud.ps1` auto-detect a local `terraform` CLI and fall back to Docker `hashicorp/terraform:1.10`. GitHub Actions enforces `terraform fmt -check -recursive` plus `init -backend=false && validate` on the root selector, `aws/`, and `gcp/` stacks in CI (`terraform-validate`).

### 2. Internal-Only SRE Monitor Boundary (`status-monitor-service:8095`)
- **Cloud firewall enforcement**:
  - On **AWS**, ports `8095` (`status-monitor-service`) and `3000` (Grafana) are placed exclusively inside `aws_security_group.internal` scoped to `var.vpc_cidr` — **never** `0.0.0.0/0`. SSH (`22`) is restricted to `var.allowed_ssh_cidr` (rejecting `0.0.0.0/0`).
  - On **GCP**, ports `8095` and `3000` are placed exclusively inside `google_compute_firewall.internal_services` scoped to `var.subnet_cidr` — **never** `0.0.0.0/0`. SSH (`22`) is restricted strictly to GCP **Identity-Aware Proxy (`35.235.240.0/20`)**.
- **Host binding defaults**: Both `user_data.sh.tftpl` and `startup.sh.tftpl` write `STATUS_MONITOR_BIND=127.0.0.1:8095` and `GRAFANA_BIND=127.0.0.1:3000` to `/opt/nexuspay/.env.cloud`.
- **Kubernetes / Helm enforcement**: `deploy/helm/nexuspay/values.yaml` registers `status-monitor-service` with `port: 8095`, `serviceType: ClusterIP`, and `internalOnly: true`. `templates/istio/virtualservice.yaml` exposes only `/` (`api-gateway`) and `/graphql` (`graphql-gateway`) — **no public Istio route** is ever created for `status-monitor-service`.
- **Access path**: Operators access `status-monitor-service:8095` and Grafana `:3000` solely through SSH local port forwarding (AWS), IAP tunneling (GCP), or `kubectl port-forward` (Kubernetes).

## Trade-Offs

| Dimension | Decision Chosen | Alternative Rejected |
| :--- | :--- | :--- |
| **Root selector vs separate repos** | Unified root selector + standalone `aws/` and `gcp/` folders sharing reusable modules | Separate repos (drifts outputs/conventions) or Terragrunt (extra CLI prerequisite) |
| **AWS Secrets vs `random_password`** | `random_password` for RDS to avoid `$0.40/secret/mo` AWS Secrets Manager fees | `manage_master_user_password = true` (incurs small recurring charge outside Free Tier) |
| **AWS private egress** | Omit NAT Gateway to preserve Free Tier | NAT Gateway (`~$32/mo` fixed cost breaks Free-Tier promise) |
| **SRE monitor exposure** | Internal-only + SSH/IAP/`kubectl port-forward` | Public route behind Basic Auth (unnecessary public attack surface) |

## Consequences
- **Positive**: Users pick AWS or GCP with one variable or interactive script and get identical unified outputs and cost guardrails.
- **Positive**: CI continuously verifies formatting and schema validity for all three Terraform entrypoints without storing cloud credentials.
- **Positive**: Operational consoles (`:8095`, `:3000`) remain invisible to the public internet across AWS, GCP, and Kubernetes.
- **Negative**: Developers on a single `t3.micro` / `e2-micro` VM face tight RAM (~1 GB) and must run a subset of services or rely on external RDS + JVM tuning.
- **Negative**: AWS Free Tier expires after 12 months for EC2/RDS, and public IPv4 / egress nuances require explicit teardown via `terraform destroy` to stay at `$0`.
