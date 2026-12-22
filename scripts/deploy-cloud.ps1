<#
.SYNOPSIS
    Interactive multi-cloud Free-Tier Terraform runner for NexusPay (AWS or GCP).
.DESCRIPTION
    Prompts for AWS vs GCP, region/project, and action (validate, plan, apply, destroy).
    Uses local terraform CLI if installed, otherwise falls back to Docker (hashicorp/terraform:1.10).
.PARAMETER Cloud
    Target cloud provider: aws or gcp.
.PARAMETER Action
    Terraform action: validate, plan, apply, or destroy.
.PARAMETER Region
    AWS region (e.g., us-east-1) or GCP Always-Free region (us-central1, us-east1, us-west1).
.PARAMETER ProjectId
    GCP Project ID (required when Cloud is gcp for plan/apply/destroy).
.PARAMETER AllowedSshCidr
    Trusted IPv4 CIDR allowed for SSH on AWS (e.g., 203.0.113.10/32). Never 0.0.0.0/0.
.PARAMETER BudgetAlertEmail
    Optional email address for the AWS $5/mo Budget guardrail alert.
.PARAMETER AutoApprove
    Pass -auto-approve to apply or destroy.
.EXAMPLE
    .\scripts\deploy-cloud.ps1
.EXAMPLE
    .\scripts\deploy-cloud.ps1 -Cloud aws -Action validate
.EXAMPLE
    .\scripts\deploy-cloud.ps1 -Cloud gcp -Action plan -Region us-central1 -ProjectId my-gcp-project
#>
param(
    [ValidateSet("", "aws", "gcp")]
    [string]$Cloud = "",

    [ValidateSet("", "validate", "plan", "apply", "destroy")]
    [string]$Action = "",

    [string]$Region = "",
    [string]$ProjectId = "",
    [string]$AllowedSshCidr = "",
    [string]$BudgetAlertEmail = "",
    [switch]$AutoApprove
)

$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$TfRoot = Join-Path $RootDir "deploy\terraform"
$TfImage = "hashicorp/terraform:1.10"

$UseDocker = $false
if (Get-Command terraform -ErrorAction SilentlyContinue) {
    $tfVersion = (terraform version | Select-Object -First 1)
    Write-Host "==> Using local terraform: $tfVersion" -ForegroundColor Cyan
} elseif (Get-Command docker -ErrorAction SilentlyContinue) {
    $UseDocker = $true
    Write-Host "==> Local terraform CLI not found; falling back to Docker ($TfImage)." -ForegroundColor Yellow
} else {
    throw "Neither 'terraform' nor 'docker' is installed."
}

function Invoke-TerraformCmd {
    param(
        [string[]]$Arguments
    )

    if ($UseDocker) {
        $dockerArgs = @("run", "--rm")
        if (-not [Console]::IsInputRedirected -and -not [Console]::IsOutputRedirected) {
            $dockerArgs += "-it"
        }

        foreach ($varName in @("AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN", "AWS_PROFILE", "AWS_REGION", "GOOGLE_APPLICATION_CREDENTIALS", "CLOUDSDK_CORE_PROJECT")) {
            $val = [Environment]::GetEnvironmentVariable($varName)
            if (-not [string]::IsNullOrEmpty($val)) {
                $dockerArgs += @("-e", "$varName=$val")
            }
        }

        $awsDir = Join-Path $HOME ".aws"
        if (Test-Path $awsDir) {
            $dockerArgs += @("-v", "${awsDir}:/root/.aws:ro")
        }

        $gcloudDir = Join-Path $HOME ".config\gcloud"
        if (Test-Path $gcloudDir) {
            $dockerArgs += @("-v", "${gcloudDir}:/root/.config/gcloud:ro")
        }

        $dockerArgs += @("-v", "${TfRoot}:/workspace", "-w", "/workspace", $TfImage)
        $dockerArgs += $Arguments

        & docker @dockerArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Docker terraform command failed with exit code $LASTEXITCODE"
        }
    } else {
        Push-Location $TfRoot
        try {
            & terraform @Arguments
            if ($LASTEXITCODE -ne 0) {
                throw "Terraform command failed with exit code $LASTEXITCODE"
            }
        } finally {
            Pop-Location
        }
    }
}

if ([string]::IsNullOrWhiteSpace($Cloud)) {
    Write-Host "Select target cloud provider:" -ForegroundColor Green
    Write-Host "  1) aws (AWS Free Tier: EC2 t3.micro + optional RDS db.t3.micro)"
    Write-Host "  2) gcp (GCP Always Free: Compute Engine e2-micro in US region)"
    $choice = Read-Host "Enter 1 or 2 [1]"
    if ([string]::IsNullOrWhiteSpace($choice)) { $choice = "1" }
    switch ($choice.ToLowerInvariant()) {
        "1"   { $Cloud = "aws" }
        "aws" { $Cloud = "aws" }
        "2"   { $Cloud = "gcp" }
        "gcp" { $Cloud = "gcp" }
        default { throw "Invalid cloud selection: $choice" }
    }
}

if ([string]::IsNullOrWhiteSpace($Action)) {
    $inputAction = Read-Host "Action (validate | plan | apply | destroy) [validate]"
    if ([string]::IsNullOrWhiteSpace($inputAction)) { $inputAction = "validate" }
    $Action = $inputAction.ToLowerInvariant()
    if ($Action -notin @("validate", "plan", "apply", "destroy")) {
        throw "Invalid action: $Action"
    }
}

$tfVars = @("-var", "cloud_provider=$Cloud")

if ($Cloud -eq "aws") {
    if ([string]::IsNullOrWhiteSpace($Region)) {
        $Region = Read-Host "AWS region [us-east-1]"
        if ([string]::IsNullOrWhiteSpace($Region)) { $Region = "us-east-1" }
    }
    $tfVars += @("-var", "aws_region=$Region")

    if ($Action -ne "validate") {
        if ([string]::IsNullOrWhiteSpace($AllowedSshCidr)) {
            $AllowedSshCidr = Read-Host "Allowed SSH CIDR (your IP/32, never 0.0.0.0/0) [127.0.0.1/32]"
            if ([string]::IsNullOrWhiteSpace($AllowedSshCidr)) { $AllowedSshCidr = "127.0.0.1/32" }
        }
        $tfVars += @("-var", "allowed_ssh_cidr=$AllowedSshCidr")

        if ([string]::IsNullOrWhiteSpace($BudgetAlertEmail)) {
            $BudgetAlertEmail = Read-Host "AWS `$5/mo Budget alert email (blank to skip)"
        }
        if (-not [string]::IsNullOrWhiteSpace($BudgetAlertEmail)) {
            $tfVars += @("-var", "budget_alert_email=$BudgetAlertEmail")
        }
    }
} else {
    if ([string]::IsNullOrWhiteSpace($Region)) {
        $Region = Read-Host "GCP Always-Free region (us-central1 | us-east1 | us-west1) [us-central1]"
        if ([string]::IsNullOrWhiteSpace($Region)) { $Region = "us-central1" }
    }
    if ($Region -notin @("us-central1", "us-east1", "us-west1")) {
        throw "GCP Always-Free e2-micro requires us-central1, us-east1, or us-west1 (got '$Region')."
    }
    $tfVars += @("-var", "gcp_region=$Region")

    if ($Action -ne "validate") {
        if ([string]::IsNullOrWhiteSpace($ProjectId)) {
            $ProjectId = Read-Host "GCP Project ID"
        }
        if ([string]::IsNullOrWhiteSpace($ProjectId)) {
            throw "GCP Project ID is required for '$Action'."
        }
        $tfVars += @("-var", "gcp_project_id=$ProjectId")
    }
}

Write-Host "`n==> Cloud: $Cloud | Region: $Region | Action: $Action" -ForegroundColor Cyan

if ($Action -eq "validate") {
    Invoke-TerraformCmd -Arguments @("init", "-backend=false", "-input=false")
    Invoke-TerraformCmd -Arguments @("validate")
    Write-Host "==> Validation succeeded for root selector ($Cloud)." -ForegroundColor Green
    exit 0
}

Invoke-TerraformCmd -Arguments @("init", "-input=false")

$cmdArgs = @($Action) + $tfVars
if ($AutoApprove -and ($Action -eq "apply" -or $Action -eq "destroy")) {
    $cmdArgs += "-auto-approve"
}

Invoke-TerraformCmd -Arguments $cmdArgs

if ($Action -eq "apply") {
    Write-Host "`n==> Private tunnel command for status-monitor-service (8095) and Grafana (3000):" -ForegroundColor Green
    Invoke-TerraformCmd -Arguments @("output", "-raw", "internal_status_monitor_tunnel_command")
}
