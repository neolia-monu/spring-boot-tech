variable "cloud_provider" {
  description = "Target cloud provider for NexusPay Free-Tier deployment: 'aws' or 'gcp'."
  type        = string
  default     = "aws"

  validation {
    condition     = contains(["aws", "gcp"], var.cloud_provider)
    error_message = "cloud_provider must be either 'aws' or 'gcp'."
  }
}

variable "project_name" {
  description = "Short project prefix used for resource naming and tags/labels."
  type        = string
  default     = "nexuspay"
}

variable "environment" {
  description = "Deployment environment label (e.g., dev, staging, demo)."
  type        = string
  default     = "dev"
}

# ------------------------------------------------------------------------------
# AWS Options (used when cloud_provider = "aws")
# ------------------------------------------------------------------------------

variable "aws_region" {
  description = "Target AWS region."
  type        = string
  default     = "us-east-1"
}

variable "aws_instance_type" {
  description = "AWS EC2 Free-Tier instance type (t2.micro or t3.micro)."
  type        = string
  default     = "t3.micro"

  validation {
    condition     = contains(["t2.micro", "t3.micro"], var.aws_instance_type)
    error_message = "aws_instance_type must be t2.micro or t3.micro."
  }
}

variable "allowed_ssh_cidr" {
  description = "Trusted IPv4 CIDR allowed to SSH into the AWS EC2 host (e.g., 203.0.113.10/32). Never 0.0.0.0/0."
  type        = string
  default     = "127.0.0.1/32"

  validation {
    condition     = can(cidrhost(var.allowed_ssh_cidr, 0)) && var.allowed_ssh_cidr != "0.0.0.0/0"
    error_message = "allowed_ssh_cidr must be a valid IPv4 CIDR and must NOT be 0.0.0.0/0."
  }
}

variable "aws_ssh_key_name" {
  description = "Optional existing AWS EC2 key pair name for SSH access."
  type        = string
  default     = null
}

variable "enable_rds" {
  description = "Provision an optional Free-Tier AWS RDS PostgreSQL instance."
  type        = bool
  default     = true
}

variable "rds_instance_class" {
  description = "AWS RDS Free-Tier instance class (db.t3.micro or db.t4g.micro)."
  type        = string
  default     = "db.t3.micro"
}

variable "rds_password" {
  description = "Optional master password for RDS PostgreSQL (auto-generated when empty)."
  type        = string
  default     = ""
  sensitive   = true
}

variable "budget_alert_email" {
  description = "Email address for the $5/mo AWS Budget guardrail alert (skipped when empty)."
  type        = string
  default     = ""
}

# ------------------------------------------------------------------------------
# GCP Options (used when cloud_provider = "gcp")
# ------------------------------------------------------------------------------

variable "gcp_project_id" {
  description = "GCP Project ID (required when cloud_provider = 'gcp')."
  type        = string
  default     = ""
}

variable "gcp_region" {
  description = "GCP Always-Free US region (us-central1, us-east1, or us-west1)."
  type        = string
  default     = "us-central1"

  validation {
    condition     = contains(["us-central1", "us-east1", "us-west1"], var.gcp_region)
    error_message = "gcp_region must be one of us-central1, us-east1, or us-west1 for Always-Free e2-micro eligibility."
  }
}

variable "gcp_zone" {
  description = "Optional GCP zone override inside gcp_region."
  type        = string
  default     = ""
}

variable "enable_cloud_run_edge" {
  description = "Optionally enable a Cloud Run v2 edge service placeholder on GCP (Always Free: 2M req/mo)."
  type        = bool
  default     = false
}

variable "cloud_run_edge_image" {
  description = "Container image URI for the optional GCP Cloud Run v2 edge service."
  type        = string
  default     = "us-docker.pkg.dev/cloudrun/container/hello"
}
