locals {
  name_prefix = "${var.project_name}-${var.environment}"
  azs         = slice(data.aws_availability_zones.available.names, 0, 2)

  public_subnet_cidrs  = [cidrsubnet(var.vpc_cidr, 8, 1), cidrsubnet(var.vpc_cidr, 8, 2)]
  private_subnet_cidrs = [cidrsubnet(var.vpc_cidr, 8, 11), cidrsubnet(var.vpc_cidr, 8, 12)]

  common_tags = merge(
    {
      Project     = var.project_name
      Environment = var.environment
      ManagedBy   = "terraform"
      CostProfile = "free-tier"
    },
    var.tags
  )
}

data "aws_availability_zones" "available" {
  state = "available"
}

data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]

  filter {
    name   = "name"
    values = ["al2023-ami-2023*-x86_64"]
  }

  filter {
    name   = "architecture"
    values = ["x86_64"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }

  filter {
    name   = "root-device-type"
    values = ["ebs"]
  }
}

# ------------------------------------------------------------------------------
# Networking: VPC, 2x Public Subnets, 2x Private Subnets (no paid NAT Gateway)
# ------------------------------------------------------------------------------

resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-vpc"
  })
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-igw"
  })
}

resource "aws_subnet" "public" {
  count                   = 2
  vpc_id                  = aws_vpc.main.id
  cidr_block              = local.public_subnet_cidrs[count.index]
  availability_zone       = local.azs[count.index]
  map_public_ip_on_launch = true

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-public-${count.index + 1}"
    Tier = "public"
  })
}

resource "aws_subnet" "private" {
  count                   = 2
  vpc_id                  = aws_vpc.main.id
  cidr_block              = local.private_subnet_cidrs[count.index]
  availability_zone       = local.azs[count.index]
  map_public_ip_on_launch = false

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-private-${count.index + 1}"
    Tier = "private"
  })
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-public-rt"
  })
}

resource "aws_route_table_association" "public" {
  count          = 2
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

# Private route table intentionally omits a NAT Gateway (~$32/mo) to stay Free Tier.
resource "aws_route_table" "private" {
  vpc_id = aws_vpc.main.id

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-private-rt"
  })
}

resource "aws_route_table_association" "private" {
  count          = 2
  subnet_id      = aws_subnet.private[count.index].id
  route_table_id = aws_route_table.private.id
}

# ------------------------------------------------------------------------------
# Security Groups
# - edge: public HTTP/HTTPS/API Gateway (80, 443, 8080) + restricted SSH (22)
# - internal: VPC-only for internal services, Grafana (3000), and status-monitor (8095)
# - rds: PostgreSQL (5432) strictly from edge/internal security groups
# ------------------------------------------------------------------------------

resource "aws_security_group" "edge" {
  name        = "${local.name_prefix}-edge-sg"
  description = "Public edge ingress (80/443/8080) and restricted SSH access."
  vpc_id      = aws_vpc.main.id

  ingress {
    description = "HTTP"
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = var.public_edge_cidrs
  }

  ingress {
    description = "HTTPS"
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = var.public_edge_cidrs
  }

  ingress {
    description = "NexusPay API Gateway"
    from_port   = 8080
    to_port     = 8080
    protocol    = "tcp"
    cidr_blocks = var.public_edge_cidrs
  }

  ingress {
    description = "Restricted SSH (also used for private tunnels to Grafana:3000 and status-monitor:8095)"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.allowed_ssh_cidr]
  }

  egress {
    description = "Allow all outbound traffic"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-edge-sg"
  })
}

resource "aws_security_group" "internal" {
  name        = "${local.name_prefix}-internal-sg"
  description = "Internal VPC-only access for microservices, Grafana (3000), and status-monitor-service (8095)."
  vpc_id      = aws_vpc.main.id

  ingress {
    description = "Internal Spring Boot services (8081-8086)"
    from_port   = 8081
    to_port     = 8086
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  ingress {
    description = "Discovery (8761), Config Server (8888), Auth (9000)"
    from_port   = 8761
    to_port     = 9000
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  ingress {
    description = "Prometheus (9090) and Ledger gRPC (9091)"
    from_port   = 9090
    to_port     = 9091
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  ingress {
    description = "Grafana UI (internal-only, access via SSH tunnel)"
    from_port   = 3000
    to_port     = 3000
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  ingress {
    description = "status-monitor-service (internal-only SRE console, NEVER public)"
    from_port   = 8095
    to_port     = 8095
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  egress {
    description = "Allow VPC outbound traffic"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = [var.vpc_cidr]
  }

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-internal-sg"
  })
}

resource "aws_security_group" "rds" {
  count       = var.enable_rds ? 1 : 0
  name        = "${local.name_prefix}-rds-sg"
  description = "Private RDS PostgreSQL access restricted to internal/edge security groups."
  vpc_id      = aws_vpc.main.id

  ingress {
    description     = "PostgreSQL from app hosts"
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_security_group.edge.id, aws_security_group.internal.id]
  }

  egress {
    description = "Allow VPC egress"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = [var.vpc_cidr]
  }

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-rds-sg"
  })
}

# ------------------------------------------------------------------------------
# Compute: EC2 Free-Tier Host (Amazon Linux 2023 + Docker & Compose)
# ------------------------------------------------------------------------------

resource "aws_instance" "app" {
  ami                         = data.aws_ami.al2023.id
  instance_type               = var.instance_type
  subnet_id                   = aws_subnet.public[0].id
  vpc_security_group_ids      = [aws_security_group.edge.id, aws_security_group.internal.id]
  key_name                    = var.ssh_key_name
  associate_public_ip_address = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  root_block_device {
    volume_type           = "gp3"
    volume_size           = var.root_volume_size_gb
    encrypted             = true
    delete_on_termination = true
  }

  user_data = templatefile("${path.module}/templates/user_data.sh.tftpl", {
    project_name   = var.project_name
    environment    = var.environment
    aws_region     = var.aws_region
    ecr_repo_url   = aws_ecr_repository.nexuspay.repository_url
    rds_endpoint   = var.enable_rds ? aws_db_instance.postgres[0].address : ""
    rds_db_name    = var.rds_db_name
    log_group_name = aws_cloudwatch_log_group.nexuspay.name
  })

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-app-host"
  })
}

# ------------------------------------------------------------------------------
# Optional Database: RDS PostgreSQL (Free-Tier db.t3.micro / db.t4g.micro, 20 GB gp2)
# ------------------------------------------------------------------------------

resource "random_password" "rds" {
  count   = var.enable_rds && var.rds_password == "" ? 1 : 0
  length  = 24
  special = false
}

resource "aws_db_subnet_group" "main" {
  count      = var.enable_rds ? 1 : 0
  name       = "${local.name_prefix}-db-subnets"
  subnet_ids = aws_subnet.private[*].id

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-db-subnets"
  })
}

resource "aws_db_instance" "postgres" {
  count                      = var.enable_rds ? 1 : 0
  identifier                 = "${local.name_prefix}-postgres"
  engine                     = "postgres"
  engine_version             = var.rds_engine_version
  instance_class             = var.rds_instance_class
  allocated_storage          = var.rds_allocated_storage_gb
  storage_type               = "gp2"
  storage_encrypted          = true
  db_name                    = var.rds_db_name
  username                   = var.rds_username
  password                   = var.rds_password != "" ? var.rds_password : random_password.rds[0].result
  db_subnet_group_name       = aws_db_subnet_group.main[0].name
  vpc_security_group_ids     = [aws_security_group.rds[0].id]
  publicly_accessible        = false
  multi_az                   = false
  backup_retention_period    = 1
  skip_final_snapshot        = true
  deletion_protection        = false
  auto_minor_version_upgrade = true

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-postgres"
  })
}

# ------------------------------------------------------------------------------
# Container Registry (ECR), CloudWatch Logs (7-day retention), and $5 Budget Alert
# ------------------------------------------------------------------------------

resource "aws_ecr_repository" "nexuspay" {
  name                 = "${local.name_prefix}-services"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }

  tags = merge(local.common_tags, {
    Name = "${local.name_prefix}-ecr"
  })
}

resource "aws_ecr_lifecycle_policy" "nexuspay" {
  repository = aws_ecr_repository.nexuspay.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Keep only the last 3 images to stay within the 500 MB AWS Free Tier limit."
        selection = {
          tagStatus   = "any"
          countType   = "imageCountMoreThan"
          countNumber = 3
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

resource "aws_cloudwatch_log_group" "nexuspay" {
  name              = "/${var.project_name}/${var.environment}/app"
  retention_in_days = 7

  tags = local.common_tags
}

resource "aws_budgets_budget" "monthly_guardrail" {
  count        = var.budget_alert_email != "" ? 1 : 0
  name         = "${local.name_prefix}-monthly-guardrail"
  budget_type  = "COST"
  limit_amount = tostring(var.monthly_budget_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 80
    threshold_type             = "PERCENTAGE"
    notification_type          = "ACTUAL"
    subscriber_email_addresses = [var.budget_alert_email]
  }

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 100
    threshold_type             = "PERCENTAGE"
    notification_type          = "FORECASTED"
    subscriber_email_addresses = [var.budget_alert_email]
  }
}
