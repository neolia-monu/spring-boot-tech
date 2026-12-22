<#
.SYNOPSIS
    Runs the Java 21 Virtual Threads benchmark and optionally the k6 load test.
.EXAMPLE
    .\perf\run-benchmark.ps1
.EXAMPLE
    .\perf\run-benchmark.ps1 -RunK6 -BaseUrl "http://localhost:8080" -JwtToken "<token>"
#>
param(
    [switch]$RunK6,
    [string]$BaseUrl = "http://localhost:8080",
    [string]$JwtToken = ""
)

$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot

Write-Host "==> Running Java 21 Virtual Threads Benchmark" -ForegroundColor Cyan
java "$RootDir\perf\VirtualThreadsBench.java"
if ($LASTEXITCODE -ne 0) {
    throw "VirtualThreadsBench failed with exit code $LASTEXITCODE"
}

if ($RunK6) {
    if (Get-Command k6 -ErrorAction SilentlyContinue) {
        Write-Host "`n==> Running k6 load test against $BaseUrl" -ForegroundColor Cyan
        k6 run -e "BASE_URL=$BaseUrl" -e "JWT_TOKEN=$JwtToken" "$RootDir\perf\k6\ledger-and-query-benchmark.js"
        if ($LASTEXITCODE -ne 0) {
            throw "k6 benchmark failed with exit code $LASTEXITCODE"
        }
    } else {
        Write-Warning "k6 is not installed on PATH. Install from https://k6.io/docs/get-started/installation/."
    }
} else {
    Write-Host "`n(Skipping k6 load test. Pass -RunK6 to execute against a live stack.)"
}
