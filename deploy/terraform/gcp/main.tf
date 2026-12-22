module "gcp_free_tier" {
  source = "../modules/gcp-free-tier"

  gcp_project_id        = var.gcp_project_id
  project_name          = var.project_name
  environment           = var.environment
  region                = var.region
  zone                  = var.zone
  enable_cloud_run_edge = var.enable_cloud_run_edge
  cloud_run_edge_image  = var.cloud_run_edge_image
}
