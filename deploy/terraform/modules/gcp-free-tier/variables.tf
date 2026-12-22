variable "gcp_project_id" {
  description = "GCP Project ID where Always-Free resources will be provisioned."
  type        = string
}

variable "project_name" {
  description = "Short project prefix used for resource naming and labels."
  type        = string
  default     = "nexuspay"
}

variable "environment" {
  description = "Deployment environment label (e.g., dev, staging, demo)."
  type        = string
  default     = "dev"
}

variable "region" {
  description = "GCP region restricted to Always-Free e2-micro eligible US regions."
  type        = string
  default     = "us-central1"

  validation {
    condition     = contains(["us-central1", "us-east1", "us-west1"], var.region)
    error_message = "region must be one of us-central1, us-east1, or us-west1 for GCP Always-Free e2-micro eligibility."
  }
}

variable "zone" {
  description = "Optional GCP zone override inside var.region (defaults to a valid zone per region)."
  type        = string
  default     = ""
}

variable "subnet_cidr" {
  description = "IPv4 CIDR block for the custom VPC subnet."
  type        = string
  default     = "10.30.0.0/24"

  validation {
    condition     = can(cidrhost(var.subnet_cidr, 0))
    error_message = "subnet_cidr must be a valid IPv4 CIDR block."
  }
}

variable "public_edge_cidrs" {
  description = "CIDR blocks permitted to reach public edge ports (80, 443, 8080)."
  type        = list(string)
  default     = ["0.0.0.0/0"]
}

variable "boot_disk_size_gb" {
  description = "Standard persistent disk size in GB (30 GB max for GCP Always Free)."
  type        = number
  default     = 30

  validation {
    condition     = var.boot_disk_size_gb >= 10 && var.boot_disk_size_gb <= 30
    error_message = "boot_disk_size_gb must be between 10 and 30 GB to stay within GCP Always Free."
  }
}

variable "enable_cloud_run_edge" {
  description = "Optionally deploy a Cloud Run v2 edge placeholder (Always Free: 2M requests/mo)."
  type        = bool
  default     = false
}

variable "cloud_run_edge_image" {
  description = "Container image deployed to Cloud Run v2 when enable_cloud_run_edge = true."
  type        = string
  default     = "us-docker.pkg.dev/cloudrun/container/hello"
}

variable "secret_names" {
  description = "Secret Manager secret placeholder IDs (Always Free: up to 6 active secret versions)."
  type        = list(string)
  default = [
    "nexuspay-jwt-secret",
    "nexuspay-db-password",
    "nexuspay-redis-password",
    "nexuspay-openai-api-key"
  ]

  validation {
    condition     = length(var.secret_names) <= 6
    error_message = "Keep secret_names <= 6 to remain within GCP Secret Manager Always-Free tier."
  }
}

variable "labels" {
  description = "Additional labels applied to supported GCP resources."
  type        = map(string)
  default     = {}
}
