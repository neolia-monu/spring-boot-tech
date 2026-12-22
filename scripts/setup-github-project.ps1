<#
.SYNOPSIS
    Idempotently creates and populates a GitHub Projects V2 Kanban board for NexusPay.
.DESCRIPTION
    Requires the `project` OAuth scope on `gh`:
        gh auth refresh -s project
        .\scripts\setup-github-project.ps1
.PARAMETER Owner
    GitHub user or organization login (default: neolia-monu).
.PARAMETER Repo
    Repository name (default: spring-boot-tech).
.PARAMETER ProjectTitle
    Title of the Projects V2 board (default: NexusPay Roadmap & Delivery).
#>
[CmdletBinding()]
param(
    [string]$Owner = "neolia-monu",
    [string]$Repo = "spring-boot-tech",
    [string]$ProjectTitle = "NexusPay Roadmap & Delivery"
)

$ErrorActionPreference = "Stop"
$FullRepo = "$Owner/$Repo"

Write-Host "Checking GitHub CLI authentication scopes..."
$authStatus = gh auth status 2>&1 | Out-String
if ($authStatus -notmatch "project") {
    Write-Warning "Your gh token appears to be missing the 'project' scope."
    Write-Host "Run: gh auth refresh -s project" -ForegroundColor Yellow
    exit 1
}

Write-Host "Looking for existing project '$ProjectTitle' owned by '$Owner'..."
$existingJson = gh project list --owner $Owner --format json 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Failed to list projects: $existingJson"
}
$existing = ($existingJson | ConvertFrom-Json).projects | Where-Object { $_.title -eq $ProjectTitle } | Select-Object -First 1

if ($null -eq $existing) {
    Write-Host "Creating project '$ProjectTitle'..."
    $createdJson = gh project create --owner $Owner --title $ProjectTitle --format json
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to create project '$ProjectTitle'"
    }
    $projectNumber = ($createdJson | ConvertFrom-Json).number
    Write-Host "Created project #$projectNumber" -ForegroundColor Green
} else {
    $projectNumber = $existing.number
    Write-Host "Found existing project #$projectNumber — reusing idempotently." -ForegroundColor Cyan
}

Write-Host "Fetching existing project items..."
$currentItemsJson = gh project item-list $projectNumber --owner $Owner --limit 200 --format json
$existingUrls = @{}
if ($LASTEXITCODE -eq 0 -and $currentItemsJson) {
    $parsed = $currentItemsJson | ConvertFrom-Json
    foreach ($item in $parsed.items) {
        if ($item.content -and $item.content.url) {
            $existingUrls[$item.content.url] = $true
        }
    }
}

Write-Host "Fetching all issues from $FullRepo..."
$issuesJson = gh issue list --repo $FullRepo --state all --limit 200 --json number,title,url,milestone
if ($LASTEXITCODE -ne 0) {
    throw "Failed to list issues from $FullRepo"
}
$issues = $issuesJson | ConvertFrom-Json | Sort-Object number

$added = 0
$skipped = 0
foreach ($issue in $issues) {
    if ($existingUrls.ContainsKey($issue.url)) {
        Write-Host "  [skip] #$($issue.number) $($issue.title)"
        $skipped++
        continue
    }
    gh project item-add $projectNumber --owner $Owner --url $issue.url | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "  [warn] Failed to add #$($issue.number) ($($issue.url))"
    } else {
        Write-Host "  [add ] #$($issue.number) $($issue.title)" -ForegroundColor Green
        $added++
    }
}

Write-Host ""
Write-Host "Done! Added: $added, Skipped (already present): $skipped."
Write-Host "View board: https://github.com/users/$Owner/projects/$projectNumber"
