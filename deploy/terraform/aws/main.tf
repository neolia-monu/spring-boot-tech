module "aws_free_tier" {
  source = "../modules/aws-free-tier"

  project_name       = var.project_name
  environment        = var.environment
  aws_region         = var.aws_region
  instance_type      = var.instance_type
  allowed_ssh_cidr   = var.allowed_ssh_cidr
  ssh_key_name       = var.ssh_key_name
  enable_rds         = var.enable_rds
  rds_instance_class = var.rds_instance_class
  rds_password       = var.rds_password
  budget_alert_email = var.budget_alert_email
}
