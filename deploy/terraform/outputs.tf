output "selected_cloud" {
  description = "Cloud provider selected for this deployment."
  value       = var.cloud_provider
}

output "gateway_url" {
  description = "Public URL for the NexusPay API Gateway (or Cloud Run v2 edge when enabled on GCP)."
  value = (
    var.cloud_provider == "aws"
    ? module.aws_free_tier[0].gateway_url
    : module.gcp_free_tier[0].gateway_url
  )
}

output "grafana_url" {
  description = "Grafana UI URL (always accessed through a private SSH or IAP tunnel)."
  value = (
    var.cloud_provider == "aws"
    ? module.aws_free_tier[0].grafana_url
    : module.gcp_free_tier[0].grafana_url
  )
}

output "internal_status_monitor_tunnel_command" {
  description = "Tunnel command to access internal-only status-monitor-service (8095) and Grafana (3000)."
  value = (
    var.cloud_provider == "aws"
    ? module.aws_free_tier[0].internal_status_monitor_tunnel_command
    : module.gcp_free_tier[0].internal_status_monitor_tunnel_command
  )
}

output "ssh_command" {
  description = "SSH / IAP command to connect to the provisioned VM."
  value = (
    var.cloud_provider == "aws"
    ? module.aws_free_tier[0].ssh_command
    : module.gcp_free_tier[0].ssh_command
  )
}

output "cost_guardrail_notes" {
  description = "Active Free-Tier limits and cost-avoidance guardrails for the selected cloud."
  value = (
    var.cloud_provider == "aws"
    ? module.aws_free_tier[0].cost_guardrail_notes
    : module.gcp_free_tier[0].cost_guardrail_notes
  )
}
