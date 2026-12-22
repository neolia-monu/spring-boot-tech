output "network_name" {
  description = "Name of the custom VPC network."
  value       = google_compute_network.main.name
}

output "instance_name" {
  description = "Name of the Always-Free e2-micro Compute Engine instance."
  value       = google_compute_instance.app.name
}

output "zone" {
  description = "GCP zone where the Compute Engine instance was placed."
  value       = local.zone
}

output "public_ip" {
  description = "Ephemeral external IPv4 address of the Compute Engine instance."
  value       = google_compute_instance.app.network_interface[0].access_config[0].nat_ip
}

output "gateway_url" {
  description = "Public URL for the NexusPay API Gateway (or Cloud Run v2 edge if enabled)."
  value       = var.enable_cloud_run_edge ? google_cloud_run_v2_service.edge[0].uri : "http://${google_compute_instance.app.network_interface[0].access_config[0].nat_ip}:8080"
}

output "grafana_url" {
  description = "Local URL for Grafana after opening the IAP tunnel."
  value       = "http://localhost:3000 (via IAP tunnel; port 3000 is NOT publicly exposed)"
}

output "internal_status_monitor_tunnel_command" {
  description = "IAP SSH port-forward command to reach internal-only status-monitor-service (8095) and Grafana (3000)."
  value       = "gcloud compute ssh ${google_compute_instance.app.name} --project=${var.gcp_project_id} --zone=${local.zone} --tunnel-through-iap -- -N -L 8095:127.0.0.1:8095 -L 3000:127.0.0.1:3000"
}

output "ssh_command" {
  description = "IAP SSH command to connect to the Compute Engine VM."
  value       = "gcloud compute ssh ${google_compute_instance.app.name} --project=${var.gcp_project_id} --zone=${local.zone} --tunnel-through-iap"
}

output "artifact_registry_uri" {
  description = "Artifact Registry Docker repository URI."
  value       = "${var.region}-docker.pkg.dev/${var.gcp_project_id}/${google_artifact_registry_repository.nexuspay.repository_id}"
}

output "secret_ids" {
  description = "Created Secret Manager placeholder secret IDs."
  value       = sort(keys(google_secret_manager_secret.placeholders))
}

output "cloud_run_edge_uri" {
  description = "Cloud Run v2 edge URL (empty when enable_cloud_run_edge = false)."
  value       = var.enable_cloud_run_edge ? google_cloud_run_v2_service.edge[0].uri : ""
}

output "cost_guardrail_notes" {
  description = "GCP Always-Free boundaries and cost-avoidance reminders."
  value = [
    "Compute Engine e2-micro in ${var.region} (${local.zone}) with ${var.boot_disk_size_gb} GB pd-standard disk (Always Free eligible).",
    "SSH restricted strictly to GCP IAP (35.235.240.0/20); no direct public port 22.",
    "Internal ports Grafana:3000 and status-monitor-service:8095 are subnet/IAP-tunnel-only.",
    "Artifact Registry retains 3 newest versions (stay within 0.5 GB Always Free).",
    "Secret Manager defines ${length(var.secret_names)} placeholders (Always Free allows up to 6 active secret versions).",
    var.enable_cloud_run_edge ? "Cloud Run v2 edge enabled (scale-to-zero, max 1 instance; Always Free 2M req/mo)." : "Cloud Run v2 edge disabled (enable_cloud_run_edge = false)."
  ]
}
