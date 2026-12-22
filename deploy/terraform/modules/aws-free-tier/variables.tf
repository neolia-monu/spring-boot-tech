variable "project_name" {
  description = "Short project prefix used for resource naming and tags."
  type        = string
  default     = "nexuspay"
}

variable "environment" {
  description = "Deployment environment label (e.g., dev, staging, demo)."
  type        = string
  default     = "dev"
}

variable "aws_region" {
  description = "Target AWS region."
  type        = string
  default     = "us-east-1"
}

variable "vpc_cidr" {
  description = "CIDR block for the NexusPay VPC."
  type        = string
  default     = "10.20.0.0/16"

  validation {
    condition     = can(cidrhost(var.vpc_cidr, 0))
    error_message = "vpc_cidr must be a valid IPv4 CIDR block."
  }
}

variable "public_edge_cidrs" {
  description = "CIDR blocks permitted to reach public edge ports (80, 443, 8080)."
  type        = list(string)
  default     = ["0.0.0.0/0"]
}

variable "allowed_ssh_cidr" {
  description = "Single trusted IPv4 CIDR allowed to SSH into the EC2 host (e.g., 203.0.113.10/32). Never 0.0.0.0/0."
  type        = string
  default     = "127.0.0.1/32"

  validation {
    condition     = can(cidrhost(var.allowed_ssh_cidr, 0)) && var.allowed_ssh_cidr != "0.0.0.0/0"
    error_message = "allowed_ssh_cidr must be a valid IPv4 CIDR and must NOT be 0.0.0.0/0."
  }
}

variable "instance_type" {
  description = "EC2 instance type. Restricted to AWS Free-Tier eligible micro instances."
  type        = string
  default     = "t3.micro"

  validation {
    condition     = contains(["t2.micro", "t3.micro"], var.instance_type)
    error_message = "instance_type must be one of: t2.micro, t3.micro (AWS Free-Tier eligible)."
  }
}

variable "root_volume_size_gb" {
  description = "EC2 EBS root volume size in GB (30 GB max for AWS Free Tier)."
  type        = number
  default     = 20

  validation {
    condition     = var.root_volume_size_gb >= 8 && var.root_volume_size_gb <= 30
    error_message = "root_volume_size_gb must be between 8 and 30 GB to remain inside AWS Free Tier."
  }
}

variable "ssh_key_name" {
  description = "Optional existing EC2 key pair name for SSH access."
  type        = string
  default     = null
}

variable "enable_rds" {
  description = "Provision an optional Free-Tier PostgreSQL RDS instance in private subnets."
  type        = bool
  default     = true
}

variable "rds_instance_class" {
  description = "RDS instance class. Restricted to AWS Free-Tier eligible micro classes."
  type        = string
  default     = "db.t3.micro"

  validation {
    condition     = contains(["db.t3.micro", "db.t4g.micro"], var.rds_instance_class)
    error_message = "rds_instance_class must be one of: db.t3.micro, db.t4g.micro (AWS Free-Tier eligible)."
  }
}

variable "rds_engine_version" {
  description = "PostgreSQL engine version for RDS."
  type        = string
  default     = "16"
}

variable "rds_allocated_storage_gb" {
  description = "RDS gp2 storage size in GB (20 GB max for AWS Free Tier)."
  type        = number
  default     = 20

  validation {
    condition     = var.rds_allocated_storage_gb == 20
    error_message = "rds_allocated_storage_gb must be 20 GB to remain within AWS Free Tier."
  }
}

variable "rds_db_name" {
  description = "Initial PostgreSQL database name."
  type        = string
  default     = "nexuspay"
}

variable "rds_username" {
  description = "Master username for RDS PostgreSQL."
  type        = string
  default     = "nexuspay"
}

variable "rds_password" {
  description = "Optional master password for RDS PostgreSQL. Leave empty to generate one via random_password."
  type        = string
  default     = ""
  sensitive   = true
}

variable "budget_alert_email" {
  description = "Email address for the $5/mo AWS Budget guardrail alert. Leave empty to skip creating the budget."
  type        = string
  default     = ""
}

variable "monthly_budget_usd" {
  description = "Monthly cost guardrail threshold in USD for AWS Budgets."
  type        = number
  default     = 5
}

variable "tags" {
  description = "Additional tags applied to all supported AWS resources."
  type        = map(string)
  default     = {}
}
