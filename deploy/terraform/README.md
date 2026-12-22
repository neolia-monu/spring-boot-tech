# NexusPay Multi-Cloud Free-Tier Terraform (`deploy/terraform`)

Provision NexusPay on **either AWS Free Tier OR GCP Always Free** using a single `cloud_provider` selector — or run either cloud standalone.

> **Security Boundary**: Across both clouds, `grafana` (`:3000`) and `status-monitor-service` (`:8095`) are **strictly internal-only** (never exposed to `0.0.0.0/0`). Access them exclusively through the SSH / IAP tunnel printed in `terraform output internal_status_monitor_tunnel_command`.

## Layout

```text
deploy/terraform/
├── versions.tf, variables.tf, main.tf, outputs.tf   # Root selector (cloud_provider = "aws" | "gcp")
├── terraform.tfvars.example
├── aws/                                             # Standalone AWS Free-Tier stack
├── gcp/                                             # Standalone GCP Always-Free stack
└── modules/
    ├── aws-free-tier/                               # VPC, SG, EC2 t2/t3.micro, optional RDS, ECR, CW, Budget
    └── gcp-free-tier/                               # VPC, Firewall (IAP SSH), e2-micro, AR, Secrets, optional Cloud Run v2
```

## Quick Start: Interactive Helper Scripts

From the repository root:

```bash
# macOS / Linux / Git Bash (uses local terraform CLI or falls back to Docker hashicorp/terraform:1.10)
./scripts/deploy-cloud.sh
```

```powershell
# Windows PowerShell
.\scripts\deploy-cloud.ps1
```

## Option 1: Root Selector (`cloud_provider = "aws" | "gcp"`)

```bash
cd deploy/terraform
cp terraform.tfvars.example terraform.tfvars
# Edit terraform.tfvars: set cloud_provider = "aws" (or "gcp") and your IP CIDR / GCP project ID

terraform init
terraform plan
terraform apply

# View unified endpoints & private tunnel command
terraform output
terraform output -raw internal_status_monitor_tunnel_command
```

## Option 2: Standalone AWS Free Tier (`deploy/terraform/aws`)

Requires AWS CLI credentials (`aws configure` or `AWS_PROFILE` / `AWS_ACCESS_KEY_ID` + `AWS_SECRET_ACCESS_KEY`).

```bash
cd deploy/terraform/aws
cp terraform.tfvars.example terraform.tfvars
terraform init
terraform plan -var="allowed_ssh_cidr=$(curl -s https://checkip.amazonaws.com)/32"
terraform apply
```

To tear down everything cleanly:

```bash
terraform destroy
```

## Option 3: Standalone GCP Always Free (`deploy/terraform/gcp`)

Requires Application Default Credentials (`gcloud auth application-default login`). Always-Free `e2-micro` is restricted to `us-central1`, `us-east1`, or `us-west1`.

```bash
cd deploy/terraform/gcp
cp terraform.tfvars.example terraform.tfvars
terraform init
terraform plan -var="gcp_project_id=YOUR_PROJECT_ID"
terraform apply -var="gcp_project_id=YOUR_PROJECT_ID"
```

To tear down everything cleanly:

```bash
terraform destroy -var="gcp_project_id=YOUR_PROJECT_ID"
```

## Validation Without Cloud Credentials (Docker)

```bash
docker run --rm -v "${PWD}/deploy/terraform:/workspace" -w /workspace hashicorp/terraform:1.10 fmt -check -recursive
docker run --rm -v "${PWD}/deploy/terraform:/workspace" -w /workspace hashicorp/terraform:1.10 init -backend=false
docker run --rm -v "${PWD}/deploy/terraform:/workspace" -w /workspace hashicorp/terraform:1.10 validate
```

See [docs/cloud-deployment.md](../../docs/cloud-deployment.md) for the full AWS vs GCP Free-Tier comparison, cost guardrails, and tunneling guide.
