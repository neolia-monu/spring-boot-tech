#!/usr/bin/env bash
set -euo pipefail

# Interactive multi-cloud Free-Tier Terraform runner for NexusPay (AWS or GCP).
# Uses local `terraform` CLI when available, otherwise falls back to Docker
# (hashicorp/terraform:1.10). Compatible with macOS Bash 3.2+.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
TF_ROOT="${ROOT_DIR}/deploy/terraform"
TF_IMAGE="hashicorp/terraform:1.10"

CLOUD=""
ACTION=""
REGION=""
PROJECT_ID=""
SSH_CIDR=""
BUDGET_EMAIL=""
AUTO_APPROVE="false"
NON_INTERACTIVE="false"

usage() {
  cat <<'EOF'
Usage: ./scripts/deploy-cloud.sh [options]

Options:
  --cloud <aws|gcp>          Target cloud provider
  --action <val|plan|apply|destroy>
                             Terraform action (validate|plan|apply|destroy)
  --region <region>          AWS region (e.g., us-east-1) or GCP region (us-central1|us-east1|us-west1)
  --project <gcp-project-id> GCP project ID (required when --cloud gcp for plan/apply/destroy)
  --ssh-cidr <cidr>          AWS allowed SSH CIDR (e.g., 203.0.113.10/32; never 0.0.0.0/0)
  --budget-email <email>     AWS $5/mo Budget alert email
  --auto-approve             Pass -auto-approve to apply/destroy
  --non-interactive          Fail instead of prompting for missing values
  -h, --help                 Show this help message
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --cloud)
      CLOUD="${2:-}"
      shift 2
      ;;
    --action)
      ACTION="${2:-}"
      shift 2
      ;;
    --region)
      REGION="${2:-}"
      shift 2
      ;;
    --project)
      PROJECT_ID="${2:-}"
      shift 2
      ;;
    --ssh-cidr)
      SSH_CIDR="${2:-}"
      shift 2
      ;;
    --budget-email)
      BUDGET_EMAIL="${2:-}"
      shift 2
      ;;
    --auto-approve)
      AUTO_APPROVE="true"
      shift
      ;;
    --non-interactive)
      NON_INTERACTIVE="true"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

# Detect terraform CLI or fall back to Docker image.
USE_DOCKER="false"
if command -v terraform >/dev/null 2>&1; then
  echo "==> Using local terraform: $(terraform version | head -n 1)"
elif command -v docker >/dev/null 2>&1; then
  USE_DOCKER="true"
  echo "==> Local terraform CLI not found; falling back to Docker (${TF_IMAGE})."
else
  echo "Error: neither 'terraform' nor 'docker' is installed." >&2
  exit 1
fi

run_tf() {
  local workdir_rel="$1"
  shift
  if [ "${USE_DOCKER}" = "true" ]; then
    local tty_args=()
    if [ -t 0 ] && [ -t 1 ]; then
      tty_args=(-it)
    fi
    local env_args=()
    for var_name in AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN AWS_PROFILE AWS_REGION GOOGLE_APPLICATION_CREDENTIALS CLOUDSDK_CORE_PROJECT; do
      eval "val=\${${var_name}:-}"
      if [ -n "${val}" ]; then
        env_args+=(-e "${var_name}=${val}")
      fi
    done
    local mount_aws=()
    if [ -d "${HOME}/.aws" ]; then
      mount_aws=(-v "${HOME}/.aws:/root/.aws:ro")
    fi
    local mount_gcp=()
    if [ -d "${HOME}/.config/gcloud" ]; then
      mount_gcp=(-v "${HOME}/.config/gcloud:/root/.config/gcloud:ro")
    fi
    docker run --rm \
      ${tty_args[@]+"${tty_args[@]}"} \
      ${env_args[@]+"${env_args[@]}"} \
      ${mount_aws[@]+"${mount_aws[@]}"} \
      ${mount_gcp[@]+"${mount_gcp[@]}"} \
      -v "${TF_ROOT}:/workspace" \
      -w "/workspace${workdir_rel}" \
      "${TF_IMAGE}" "$@"
  else
    (cd "${TF_ROOT}${workdir_rel}" && terraform "$@")
  fi
}

prompt_value() {
  local prompt_text="$1"
  local default_val="$2"
  local reply=""
  if [ "${NON_INTERACTIVE}" = "true" ]; then
    printf "%s" "${default_val}"
    return 0
  fi
  if [ -n "${default_val}" ]; then
    printf "%s [%s]: " "${prompt_text}" "${default_val}" >&2
  else
    printf "%s: " "${prompt_text}" >&2
  fi
  IFS= read -r reply || true
  if [ -z "${reply}" ]; then
    printf "%s" "${default_val}"
  else
    printf "%s" "${reply}"
  fi
}

# Interactive prompts when flags are omitted.
if [ -z "${CLOUD}" ]; then
  if [ "${NON_INTERACTIVE}" = "true" ]; then
    echo "Error: --cloud is required in --non-interactive mode." >&2
    exit 1
  fi
  echo "Select target cloud provider:"
  echo "  1) aws (AWS Free Tier: EC2 t3.micro + optional RDS db.t3.micro)"
  echo "  2) gcp (GCP Always Free: Compute Engine e2-micro in US region)"
  choice="$(prompt_value "Enter 1 or 2" "1")"
  case "${choice}" in
    1|aws|AWS) CLOUD="aws" ;;
    2|gcp|GCP) CLOUD="gcp" ;;
    *)
      echo "Invalid cloud selection: ${choice}" >&2
      exit 1
      ;;
  esac
fi

case "${CLOUD}" in
  aws|gcp) ;;
  *)
    echo "Error: --cloud must be 'aws' or 'gcp' (got '${CLOUD}')." >&2
    exit 1
    ;;
esac

if [ -z "${ACTION}" ]; then
  if [ "${NON_INTERACTIVE}" = "true" ]; then
    ACTION="validate"
  else
    echo "Select Terraform action:"
    echo "  validate | plan | apply | destroy"
    ACTION="$(prompt_value "Action" "validate")"
  fi
fi

case "${ACTION}" in
  validate|plan|apply|destroy) ;;
  *)
    echo "Error: --action must be validate, plan, apply, or destroy (got '${ACTION}')." >&2
    exit 1
    ;;
esac

TF_VARS=(-var "cloud_provider=${CLOUD}")

if [ "${CLOUD}" = "aws" ]; then
  if [ -z "${REGION}" ]; then
    REGION="$(prompt_value "AWS region" "us-east-1")"
  fi
  TF_VARS+=(-var "aws_region=${REGION}")

  if [ "${ACTION}" != "validate" ]; then
    if [ -z "${SSH_CIDR}" ]; then
      SSH_CIDR="$(prompt_value "Allowed SSH CIDR (your IP/32, never 0.0.0.0/0)" "127.0.0.1/32")"
    fi
    TF_VARS+=(-var "allowed_ssh_cidr=${SSH_CIDR}")

    if [ -z "${BUDGET_EMAIL}" ] && [ "${NON_INTERACTIVE}" != "true" ]; then
      BUDGET_EMAIL="$(prompt_value "AWS \$5/mo Budget alert email (blank to skip)" "")"
    fi
    if [ -n "${BUDGET_EMAIL}" ]; then
      TF_VARS+=(-var "budget_alert_email=${BUDGET_EMAIL}")
    fi
  fi
else
  if [ -z "${REGION}" ]; then
    REGION="$(prompt_value "GCP Always-Free region (us-central1|us-east1|us-west1)" "us-central1")"
  fi
  case "${REGION}" in
    us-central1|us-east1|us-west1) ;;
    *)
      echo "Error: GCP Always-Free e2-micro requires us-central1, us-east1, or us-west1 (got '${REGION}')." >&2
      exit 1
      ;;
  esac
  TF_VARS+=(-var "gcp_region=${REGION}")

  if [ "${ACTION}" != "validate" ]; then
    if [ -z "${PROJECT_ID}" ]; then
      PROJECT_ID="$(prompt_value "GCP Project ID" "")"
    fi
    if [ -z "${PROJECT_ID}" ]; then
      echo "Error: GCP Project ID is required for '${ACTION}'." >&2
      exit 1
    fi
    TF_VARS+=(-var "gcp_project_id=${PROJECT_ID}")
  fi
fi

echo ""
echo "==> Cloud: ${CLOUD} | Region: ${REGION} | Action: ${ACTION}"

if [ "${ACTION}" = "validate" ]; then
  run_tf "" init -backend=false -input=false
  run_tf "" validate
  echo "==> Validation succeeded for root selector (${CLOUD})."
  exit 0
fi

run_tf "" init -input=false

EXTRA_ARGS=()
if [ "${AUTO_APPROVE}" = "true" ] && { [ "${ACTION}" = "apply" ] || [ "${ACTION}" = "destroy" ]; }; then
  EXTRA_ARGS+=(-auto-approve)
fi

run_tf "" "${ACTION}" "${TF_VARS[@]}" ${EXTRA_ARGS[@]+"${EXTRA_ARGS[@]}"}

if [ "${ACTION}" = "apply" ]; then
  echo ""
  echo "==> Private tunnel command for status-monitor-service (8095) and Grafana (3000):"
  run_tf "" output -raw internal_status_monitor_tunnel_command || true
  echo ""
fi
