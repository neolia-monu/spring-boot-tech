output "vpc_id" {
  description = "ID of the created VPC."
  value       = aws_vpc.main.id
}

output "instance_id" {
  description = "ID of the EC2 application host."
  value       = aws_instance.app.id
}

output "public_ip" {
  description = "Public IPv4 address of the EC2 application host."
  value       = aws_instance.app.public_ip
}

output "gateway_url" {
  description = "Public URL for the NexusPay API Gateway."
  value       = "http://${aws_instance.app.public_ip}:8080"
}

output "grafana_url" {
  description = "Local URL for Grafana after opening the SSH tunnel."
  value       = "http://localhost:3000 (via SSH tunnel; port 3000 is NOT publicly exposed)"
}

output "internal_status_monitor_tunnel_command" {
  description = "SSH port-forward command to reach internal-only status-monitor-service (8095) and Grafana (3000)."
  value       = "ssh -i ~/.ssh/${coalesce(var.ssh_key_name, "nexuspay.pem")} -N -L 8095:127.0.0.1:8095 -L 3000:127.0.0.1:3000 ec2-user@${aws_instance.app.public_ip}"
}

output "ssh_command" {
  description = "SSH command to connect to the EC2 host."
  value       = "ssh -i ~/.ssh/${coalesce(var.ssh_key_name, "nexuspay.pem")} ec2-user@${aws_instance.app.public_ip}"
}

output "ecr_repository_url" {
  description = "ECR repository URL for NexusPay service images."
  value       = aws_ecr_repository.nexuspay.repository_url
}

output "rds_endpoint" {
  description = "Private RDS PostgreSQL endpoint (empty when enable_rds = false)."
  value       = var.enable_rds ? aws_db_instance.postgres[0].address : ""
}

output "cloudwatch_log_group" {
  description = "CloudWatch Log Group name (7-day retention)."
  value       = aws_cloudwatch_log_group.nexuspay.name
}

output "budget_guardrail_enabled" {
  description = "Whether the monthly AWS Budget alert guardrail was created."
  value       = var.budget_alert_email != ""
}

output "cost_guardrail_notes" {
  description = "AWS Free-Tier boundaries and cost-avoidance reminders."
  value = [
    "EC2 ${var.instance_type} (750 hrs/mo for 12 months) and ${var.root_volume_size_gb} GB gp3 EBS (within 30 GB Free Tier).",
    var.enable_rds ? "RDS PostgreSQL ${var.rds_instance_class}, 20 GB gp2, Single-AZ (750 hrs/mo for 12 months; private subnets only)." : "RDS disabled (run PostgreSQL in Docker Compose on EC2).",
    "No NAT Gateway deployed (saves ~$32/mo).",
    "ECR lifecycle policy retains last 3 images (stay within 500 MB Always Free).",
    "CloudWatch Logs retention capped at 7 days.",
    "Internal ports Grafana:3000 and status-monitor-service:8095 are VPC/tunnel-only.",
    "Public IPv4 addresses carry a nominal hourly charge ($0.005/hr) beyond Free Tier 750 hrs/mo.",
    var.budget_alert_email != "" ? "AWS Budgets alert active at USD ${var.monthly_budget_usd}/mo (80% actual, 100% forecasted)." : "Set budget_alert_email to enable the USD ${var.monthly_budget_usd}/mo AWS Budget guardrail."
  ]
}
