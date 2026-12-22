variable "gcp_project_id" {
  description = "GCP Project ID for Always-Free deployment."
  type        = string
}

variable "project_name" {
  description = "Short project prefix used for resource naming and labels."
  type        = string
  default     = "nexuspay"
}

variable "environment" {
  description = "Deployment environment label."
  type        = string
  default     = "dev"
}

variable "region" {
  description = "GCP Always-Free US region (us-central1, us-east1, or us-west1)."
  type        = string
  default     = "us-central1"
}

variable "zone" {
  description = "Optional GCP zone override inside var.region."
  type        = string
  default     = ""
}

variable "enable_cloud_run_edge" {
  description = "Optionally enable a Cloud Run v2 edge service placeholder (Always Free: 2M req/mo)."
  type        = bool
  default     = false
}

variable "cloud_run_edge_image" {
  description = "Container image deployed to Cloud Run v2 when enable_cloud_run_edge = true."
  type        = string
  default     = "us-docker.pkg.dev/cloudrun/container/hello"
}
