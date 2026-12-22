output "gateway_url" {
  value = module.aws_free_tier.gateway_url
}

output "grafana_url" {
  value = module.aws_free_tier.grafana_url
}

output "internal_status_monitor_tunnel_command" {
  value = module.aws_free_tier.internal_status_monitor_tunnel_command
}

output "ssh_command" {
  value = module.aws_free_tier.ssh_command
}

output "ecr_repository_url" {
  value = module.aws_free_tier.ecr_repository_url
}

output "rds_endpoint" {
  value = module.aws_free_tier.rds_endpoint
}

output "cost_guardrail_notes" {
  value = module.aws_free_tier.cost_guardrail_notes
}
