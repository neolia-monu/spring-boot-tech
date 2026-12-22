output "gateway_url" {
  value = module.gcp_free_tier.gateway_url
}

output "grafana_url" {
  value = module.gcp_free_tier.grafana_url
}

output "internal_status_monitor_tunnel_command" {
  value = module.gcp_free_tier.internal_status_monitor_tunnel_command
}

output "ssh_command" {
  value = module.gcp_free_tier.ssh_command
}

output "artifact_registry_uri" {
  value = module.gcp_free_tier.artifact_registry_uri
}

output "secret_ids" {
  value = module.gcp_free_tier.secret_ids
}

output "cloud_run_edge_uri" {
  value = module.gcp_free_tier.cloud_run_edge_uri
}

output "cost_guardrail_notes" {
  value = module.gcp_free_tier.cost_guardrail_notes
}
