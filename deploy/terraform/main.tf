module "aws_free_tier" {
  count  = var.cloud_provider == "aws" ? 1 : 0
  source = "./modules/aws-free-tier"

  project_name       = var.project_name
  environment        = var.environment
  aws_region         = var.aws_region
  instance_type      = var.aws_instance_type
  allowed_ssh_cidr   = var.allowed_ssh_cidr
  ssh_key_name       = var.aws_ssh_key_name
  enable_rds         = var.enable_rds
  rds_instance_class = var.rds_instance_class
  rds_password       = var.rds_password
  budget_alert_email = var.budget_alert_email
}

module "gcp_free_tier" {
  count  = var.cloud_provider == "gcp" ? 1 : 0
  source = "./modules/gcp-free-tier"

  gcp_project_id        = var.gcp_project_id
  project_name          = var.project_name
  environment           = var.environment
  region                = var.gcp_region
  zone                  = var.gcp_zone
  enable_cloud_run_edge = var.enable_cloud_run_edge
  cloud_run_edge_image  = var.cloud_run_edge_image
}
