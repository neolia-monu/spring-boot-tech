locals {
  name_prefix = "${var.project_name}-${var.environment}"

  # us-east1 does not offer zone -a; map each Always-Free region to a valid default zone.
  default_zones = {
    us-central1 = "us-central1-a"
    us-east1    = "us-east1-b"
    us-west1    = "us-west1-a"
  }
  zone = var.zone != "" ? var.zone : local.default_zones[var.region]

  common_labels = merge(
    {
      project      = var.project_name
      environment  = var.environment
      managed_by   = "terraform"
      cost_profile = "always-free"
    },
    var.labels
  )
}

# ------------------------------------------------------------------------------
# Networking: Custom VPC, Subnet, and Zero-Trust Firewall Rules
# - public_edge: TCP 80, 443, 8080 from public_edge_cidrs
# - iap_ssh: TCP 22 strictly from GCP Identity-Aware Proxy (35.235.240.0/20)
# - internal_services: VPC-only incl. Grafana (3000) and status-monitor (8095)
# ------------------------------------------------------------------------------

resource "google_compute_network" "main" {
  name                    = "${local.name_prefix}-vpc"
  project                 = var.gcp_project_id
  auto_create_subnetworks = false
}

resource "google_compute_subnetwork" "main" {
  name                     = "${local.name_prefix}-subnet"
  project                  = var.gcp_project_id
  region                   = var.region
  network                  = google_compute_network.main.id
  ip_cidr_range            = var.subnet_cidr
  private_ip_google_access = true
}

resource "google_compute_firewall" "public_edge" {
  name        = "${local.name_prefix}-allow-edge"
  project     = var.gcp_project_id
  network     = google_compute_network.main.id
  description = "Allow public edge HTTP, HTTPS, and API Gateway (8080)."
  direction   = "INGRESS"

  allow {
    protocol = "tcp"
    ports    = ["80", "443", "8080"]
  }

  source_ranges = var.public_edge_cidrs
  target_tags   = ["nexuspay-edge"]
}

resource "google_compute_firewall" "iap_ssh" {
  name        = "${local.name_prefix}-allow-iap-ssh"
  project     = var.gcp_project_id
  network     = google_compute_network.main.id
  description = "Allow SSH strictly via GCP Identity-Aware Proxy (IAP) for admin and private tunnels."
  direction   = "INGRESS"

  allow {
    protocol = "tcp"
    ports    = ["22"]
  }

  source_ranges = ["35.235.240.0/20"]
  target_tags   = ["nexuspay-edge"]
}

resource "google_compute_firewall" "internal_services" {
  name        = "${local.name_prefix}-allow-internal"
  project     = var.gcp_project_id
  network     = google_compute_network.main.id
  description = "Internal subnet-only access incl. Grafana (3000) and status-monitor-service (8095). NEVER 0.0.0.0/0."
  direction   = "INGRESS"

  allow {
    protocol = "tcp"
    ports    = ["8081-8086", "8761", "8888", "9000", "9090", "9091", "3000", "8095"]
  }

  source_ranges = [var.subnet_cidr]
  target_tags   = ["nexuspay-internal"]
}

# ------------------------------------------------------------------------------
# Least-Privilege Service Account for the Compute Engine Host
# ------------------------------------------------------------------------------

resource "google_service_account" "app" {
  account_id   = "${substr(local.name_prefix, 0, 22)}-vm-sa"
  display_name = "NexusPay ${var.environment} Always-Free VM Service Account"
  project      = var.gcp_project_id
}

resource "google_project_iam_member" "log_writer" {
  project = var.gcp_project_id
  role    = "roles/logging.logWriter"
  member  = "serviceAccount:${google_service_account.app.email}"
}

resource "google_project_iam_member" "metric_writer" {
  project = var.gcp_project_id
  role    = "roles/monitoring.metricWriter"
  member  = "serviceAccount:${google_service_account.app.email}"
}

resource "google_project_iam_member" "secret_accessor" {
  project = var.gcp_project_id
  role    = "roles/secretmanager.secretAccessor"
  member  = "serviceAccount:${google_service_account.app.email}"
}

# ------------------------------------------------------------------------------
# Compute Engine: Always-Free e2-micro + 30 GB pd-standard Boot Disk
# ------------------------------------------------------------------------------

resource "google_compute_instance" "app" {
  name         = "${local.name_prefix}-app-vm"
  project      = var.gcp_project_id
  zone         = local.zone
  machine_type = "e2-micro"
  tags         = ["nexuspay-edge", "nexuspay-internal"]
  labels       = local.common_labels

  boot_disk {
    auto_delete = true
    initialize_params {
      image = "debian-cloud/debian-12"
      size  = var.boot_disk_size_gb
      type  = "pd-standard"
    }
  }

  network_interface {
    subnetwork = google_compute_subnetwork.main.id
    access_config {
      # Ephemeral public IPv4 (no reserved static IP fee).
    }
  }

  metadata = {
    enable-oslogin = "TRUE"
  }

  metadata_startup_script = templatefile("${path.module}/templates/startup.sh.tftpl", {
    project_name      = var.project_name
    environment       = var.environment
    gcp_project_id    = var.gcp_project_id
    gcp_region        = var.region
    artifact_repo_uri = "${var.region}-docker.pkg.dev/${var.gcp_project_id}/${google_artifact_registry_repository.nexuspay.repository_id}"
  })

  service_account {
    email  = google_service_account.app.email
    scopes = ["https://www.googleapis.com/auth/cloud-platform"]
  }

  allow_stopping_for_update = true
}

# ------------------------------------------------------------------------------
# Artifact Registry Docker Repository (cleanup policy keeps 3 newest versions)
# ------------------------------------------------------------------------------

resource "google_artifact_registry_repository" "nexuspay" {
  project       = var.gcp_project_id
  location      = var.region
  repository_id = "${local.name_prefix}-images"
  description   = "Docker images for NexusPay (Always-Free 0.5 GB limit; retains 3 newest versions)."
  format        = "DOCKER"
  labels        = local.common_labels

  cleanup_policies {
    id     = "keep-recent-three"
    action = "KEEP"
    most_recent_versions {
      keep_count = 3
    }
  }

  cleanup_policies {
    id     = "delete-older"
    action = "DELETE"
    condition {
      tag_state = "ANY"
    }
  }
}

# ------------------------------------------------------------------------------
# Secret Manager Placeholders (Always Free: up to 6 active secret versions)
# ------------------------------------------------------------------------------

resource "google_secret_manager_secret" "placeholders" {
  for_each  = toset(var.secret_names)
  project   = var.gcp_project_id
  secret_id = each.value
  labels    = local.common_labels

  replication {
    auto {}
  }
}

# ------------------------------------------------------------------------------
# Optional Cloud Run v2 Edge Service (Always Free: 2M requests/mo)
# ------------------------------------------------------------------------------

resource "google_cloud_run_v2_service" "edge" {
  count    = var.enable_cloud_run_edge ? 1 : 0
  name     = "${local.name_prefix}-edge"
  project  = var.gcp_project_id
  location = var.region
  ingress  = "INGRESS_TRAFFIC_ALL"
  labels   = local.common_labels

  template {
    scaling {
      min_instance_count = 0
      max_instance_count = 1
    }

    containers {
      image = var.cloud_run_edge_image
      resources {
        limits = {
          cpu    = "1"
          memory = "512Mi"
        }
      }
    }
  }
}
