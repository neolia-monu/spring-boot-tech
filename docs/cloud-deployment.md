# NexusPay Multi-Cloud Free-Tier Deployment Guide (AWS & GCP)

This guide covers deploying NexusPay to **either AWS Free Tier OR GCP Always Free** using Terraform (`deploy/terraform/`). Both stacks share a single root selector (`cloud_provider = "aws" | "gcp"`) and standalone folders (`deploy/terraform/aws/`, `deploy/terraform/gcp/`).

> **Zero-Trust Observability Boundary**: On both clouds, **`status-monitor-service` (`:8095`)** and **Grafana (`:3000`)** are **internal-only** and are **never** exposed to `0.0.0.0/0` (and have no public Istio route in Helm). Access them exclusively via private SSH or IAP port-forwarding.

## Honest Free-Tier Comparison: AWS vs GCP

| Capability | AWS Free Tier (`modules/aws-free-tier`) | GCP Always Free (`modules/gcp-free-tier`) |
| :--- | :--- | :--- |
| **Free-Tier Duration** | **12 months** from account creation (EC2/RDS) + **Always Free** limits (ECR/CW/Budgets) | **Always Free** (does not expire after 12 months, subject to quotas) |
| **Compute** | `t2.micro` or `t3.micro` — **750 hrs/mo** for 12 mo (`al2023`, Amazon Linux 2023) | `e2-micro` — **1 non-preemptible VM/mo** in **`us-central1`, `us-east1`, or `us-west1` ONLY** |
| **Block Storage** | **20 GB `gp3` EBS** (within 30 GB Free-Tier limit; encrypted) | **30 GB `pd-standard`** boot disk (30 GB-months Always Free) |
| **Managed Database** | Optional **RDS PostgreSQL** (`db.t3.micro` / `db.t4g.micro`, **20 GB `gp2`**, Single-AZ, **750 hrs/mo** for 12 mo, private subnets) | No Always-Free Cloud SQL (run PostgreSQL in Docker Compose on VM) |
| **Serverless Edge (Optional)** | N/A in this module | Optional **Cloud Run v2** (`enable_cloud_run_edge = true`): **2M req/mo** Always Free, scale-to-zero |
| **Container Registry** | **ECR** — **500 MB/mo** Always Free (lifecycle policy retains **last 3 images**) | **Artifact Registry** — **0.5 GB/mo** Always Free (cleanup policy retains **3 newest versions**) |
| **Secrets** | `random_password` for RDS (avoids paid `$0.40/secret/mo` AWS Secrets Manager) | **Secret Manager** — **4 placeholders** (Always Free allows up to **6 active secret versions**) |
| **Logs & Monitoring** | **CloudWatch Logs** (`retention_in_days = 7`; 5 GB ingestion Always Free) | Cloud Logging (50 GiB/mo free ingestion) |
| **SSH Access** | Direct port `22` strictly locked to `var.allowed_ssh_cidr` (`/32`, never `0.0.0.0/0`) | **Identity-Aware Proxy (IAP)** range `35.235.240.0/20` only (no public port `22`) |
| **Public IPv4 Gotcha** | Free Tier includes 750 hrs/mo of one public IPv4 on EC2; beyond that, **$0.005/hr (~$3.65/mo)** | Ephemeral IPv4 attached to a running VM is generally free within usage rules; **never reserve an unattached static IP** |
| **Hidden Cost Risks** | NAT Gateway (`~$32/mo` — **omitted**), Multi-AZ RDS (`2x` cost — **disabled**), keeping >3 ECR images | Running `e2-micro` outside US Free-Tier regions, SSD (`pd-ssd`) boot disks, exceeding 1 GB/mo egress outside North America |

> **Memory Reality Check**: Full NexusPay microservices + Kafka + PostgreSQL + Redis exceed the 1 GB RAM of `t3.micro` / `e2-micro`. On a single Free-Tier VM, run a curated subset of services or use RDS (`enable_rds = true` on AWS) plus swap/JVM tuning (`-Xmx256m` per service), or scale up when running the full 11-service stack.

## Prerequisites

- **Terraform** `>= 1.6.0` **OR** **Docker** (our scripts automatically fall back to `hashicorp/terraform:1.10`)
- For **AWS**: AWS CLI credentials (`aws configure`, `AWS_PROFILE`, or `AWS_ACCESS_KEY_ID` + `AWS_SECRET_ACCESS_KEY`)
- For **GCP**: `gcloud` CLI and Application Default Credentials (`gcloud auth application-default login`)

## Interactive Deployment (Recommended)

### macOS / Linux / Git Bash

```bash
./scripts/deploy-cloud.sh
```

Non-interactive example:

```bash
# Validate only (no cloud credentials required)
./scripts/deploy-cloud.sh --cloud aws --action validate --non-interactive

# Plan GCP Always Free
./scripts/deploy-cloud.sh --cloud gcp --region us-central1 --project my-gcp-project-id --action plan --non-interactive
```

### Windows PowerShell

```powershell
.\scripts\deploy-cloud.ps1
```

Non-interactive example:

```powershell
.\scripts\deploy-cloud.ps1 -Cloud aws -Action validate
.\scripts\deploy-cloud.ps1 -Cloud gcp -Action plan -Region us-central1 -ProjectId my-gcp-project-id
```

You can also use the Makefile shortcuts:

```bash
make tf-validate   # Runs fmt -check + init -backend=false + validate across root, aws/, and gcp/
make deploy-cloud  # Launches ./scripts/deploy-cloud.sh
```

## Exact Cost Guardrails Built Into the Modules

### AWS (`deploy/terraform/modules/aws-free-tier`)
- **Input validation**: Only `t2.micro` / `t3.micro` EC2, `8–30 GB` root EBS, `db.t3.micro` / `db.t4g.micro` RDS, and `20 GB` `gp2` RDS storage are accepted.
- **No NAT Gateway**: Private route table omits NAT Gateway (`~$32/mo` saved).
- **RDS single-AZ & non-public**: `multi_az = false`, `publicly_accessible = false`, `skip_final_snapshot = true` for clean teardown.
- **ECR lifecycle policy**: Automatically expires images beyond the **3 most recent** pushes.
- **CloudWatch Log Group**: `retention_in_days = 7`.
- **AWS Budget guardrail**: Set `budget_alert_email` to create a **$5/mo USD** `aws_budgets_budget` alerting at **80% actual** and **100% forecasted** spend.
- **SSH CIDR lock**: `allowed_ssh_cidr` rejects `0.0.0.0/0`.

### GCP (`deploy/terraform/modules/gcp-free-tier`)
- **Region validation**: `region` rejects anything outside `us-central1`, `us-east1`, `us-west1` (ensuring `e2-micro` Always-Free eligibility).
- **Storage validation**: `boot_disk_size_gb` capped at `30 GB` `pd-standard`.
- **Artifact Registry cleanup policy**: Keeps **3 newest versions** and deletes older layers.
- **Secret Manager cap**: Validation caps placeholders at **`<= 6`** active secrets.
- **Cloud Run v2 (optional)**: Disabled by default; when enabled, enforces `min_instance_count = 0`, `max_instance_count = 1`.
- **Billing alert recommendation**: Configure a GCP Billing Budget alert at **$5/mo** (50%, 80%, 100%) in **Cloud Console → Billing → Budgets & alerts** (omitted from Terraform to avoid requiring org-level `billing.budgets` IAM).

## Accessing Internal-Only Services (Private Tunnels)

`status-monitor-service` (`:8095`) and **Grafana** (`:3000`) are blocked from the public internet by both cloud firewalls **and** Helm/Istio routing.

### AWS (SSH Local Port Forward)

Print the exact command from Terraform:

```bash
terraform -chdir=deploy/terraform output -raw internal_status_monitor_tunnel_command
```

Example:

```bash
ssh -i ~/.ssh/nexuspay.pem -N -L 8095:127.0.0.1:8095 -L 3000:127.0.0.1:3000 ec2-user@<PUBLIC_IP>
```

Then open locally:
- **Status Monitor Console**: `http://localhost:8095`
- **Grafana**: `http://localhost:3000`

### GCP (IAP SSH Tunnel — Zero Public Port 22)

Print the exact command from Terraform:

```bash
terraform -chdir=deploy/terraform output -raw internal_status_monitor_tunnel_command
```

Example:

```bash
gcloud compute ssh nexuspay-dev-app-vm \
  --project=YOUR_PROJECT_ID \
  --zone=us-central1-a \
  --tunnel-through-iap \
  -- -N -L 8095:127.0.0.1:8095 -L 3000:127.0.0.1:3000
```

### Kubernetes / Helm (`deploy/helm/nexuspay`)

`status-monitor-service` is configured with `serviceType: ClusterIP` and `internalOnly: true` (no Istio `VirtualService` route). Use `kubectl port-forward`:

```bash
kubectl port-forward svc/status-monitor-service 8095:8095
```

## Zero-Cost Teardown Steps

Always destroy resources when you finish testing to guarantee **$0 ongoing cost**:

```bash
# Via interactive script
./scripts/deploy-cloud.sh --cloud aws --action destroy   # or --cloud gcp

# Or directly in Terraform
terraform -chdir=deploy/terraform destroy
```

### Post-Destroy Verification Checklist
- **AWS**:
  - Confirm **EC2 → Instances** shows no running/stopped instances and **EBS → Volumes** is empty.
  - Confirm **RDS → Databases** shows no lingering DB instances or manual snapshots.
  - Confirm **VPC → Elastic IPs** has no unassociated IPs (unassociated EIPs incur `$0.005/hr`).
  - Confirm **ECR** repository was deleted (`force_delete = true` handles non-empty repos).
- **GCP**:
  - Confirm **Compute Engine → VM instances** and **Disks** are empty.
  - Confirm **VPC network → IP addresses** has no reserved static external IPs.
  - Confirm **Artifact Registry** repo and **Cloud Run** service (if enabled) are removed.
