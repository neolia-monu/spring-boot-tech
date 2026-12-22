variable "project_name" {
  description = "Short project prefix used for resource naming and tags."
  type        = string
  default     = "nexuspay"
}

variable "environment" {
  description = "Deployment environment label."
  type        = string
  default     = "dev"
}

variable "aws_region" {
  description = "Target AWS region."
  type        = string
  default     = "us-east-1"
}

variable "instance_type" {
  description = "EC2 instance type (Free Tier: t2.micro or t3.micro)."
  type        = string
  default     = "t3.micro"
}

variable "allowed_ssh_cidr" {
  description = "Trusted IPv4 CIDR allowed for SSH (never 0.0.0.0/0)."
  type        = string
  default     = "127.0.0.1/32"
}

variable "ssh_key_name" {
  description = "Optional existing EC2 key pair name."
  type        = string
  default     = null
}

variable "enable_rds" {
  description = "Provision optional Free-Tier PostgreSQL RDS instance."
  type        = bool
  default     = true
}

variable "rds_instance_class" {
  description = "RDS instance class (Free Tier: db.t3.micro or db.t4g.micro)."
  type        = string
  default     = "db.t3.micro"
}

variable "rds_password" {
  description = "Optional master password for RDS PostgreSQL (auto-generated if empty)."
  type        = string
  default     = ""
  sensitive   = true
}

variable "budget_alert_email" {
  description = "Email address for the $5/mo AWS Budget alert guardrail."
  type        = string
  default     = ""
}
