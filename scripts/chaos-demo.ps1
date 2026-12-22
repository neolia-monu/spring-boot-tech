<#
.SYNOPSIS
    Toggles Chaos Monkey 4.0.0 assaults across NexusPay services and inspects circuit breaker health and Prometheus metrics.
.DESCRIPTION
    Demonstrates runtime fault injection against ledger-service (8081), account-query-service (8082),
    and settlement-batch-service (8083) started with the `chaos-monkey` Spring profile.
.PARAMETER Service
    Target service: ledger-service, account-query-service, settlement-batch-service, or all.
.PARAMETER Mode
    Action: status, enable-exceptions, enable-latency, disable, observe.
.PARAMETER Level
    Chaos Monkey assault level (1 = every request, N = 1 in N requests). Default: 1.
.PARAMETER LatencyMinMs
    Minimum latency in milliseconds when Mode is enable-latency. Default: 1000.
.PARAMETER LatencyMaxMs
    Maximum latency in milliseconds when Mode is enable-latency. Default: 3000.
.EXAMPLE
    .\scripts\chaos-demo.ps1 -Service settlement-batch-service -Mode enable-exceptions -Level 1
.EXAMPLE
    .\scripts\chaos-demo.ps1 -Service all -Mode observe
.EXAMPLE
    .\scripts\chaos-demo.ps1 -Service all -Mode disable
#>
param(
    [ValidateSet("ledger-service", "account-query-service", "settlement-batch-service", "all")]
    [string]$Service = "settlement-batch-service",

    [ValidateSet("status", "enable-exceptions", "enable-latency", "disable", "observe")]
    [string]$Mode = "status",

    [int]$Level = 1,
    [int]$LatencyMinMs = 1000,
    [int]$LatencyMaxMs = 3000
)

$ErrorActionPreference = "Stop"

$ServiceUrls = @{
    "ledger-service"           = "http://localhost:8081"
    "account-query-service"    = "http://localhost:8082"
    "settlement-batch-service" = "http://localhost:8083"
}

$Targets = if ($Service -eq "all") {
    @("ledger-service", "account-query-service", "settlement-batch-service")
} else {
    @($Service)
}

function Invoke-ChaosRequest {
    param(
        [string]$Method,
        [string]$Url,
        [object]$Body = $null
    )
    try {
        if ($null -ne $Body) {
            $json = $Body | ConvertTo-Json -Depth 5
            return Invoke-RestMethod -Method $Method -Uri $Url -ContentType "application/json" -Body $json -TimeoutSec 10
        }
        return Invoke-RestMethod -Method $Method -Uri $Url -TimeoutSec 10
    } catch {
        Write-Warning "Request failed for $Url : $($_.Exception.Message)"
        return $null
    }
}

foreach ($svc in $Targets) {
    $baseUrl = $ServiceUrls[$svc]
    Write-Host "`n=== $svc ($baseUrl) [$Mode] ===" -ForegroundColor Cyan

    switch ($Mode) {
        "status" {
            $status = Invoke-ChaosRequest -Method "GET" -Url "$baseUrl/actuator/chaosmonkey/status"
            $assaults = Invoke-ChaosRequest -Method "GET" -Url "$baseUrl/actuator/chaosmonkey/assaults"
            if ($status) { Write-Host "Status:   $($status | ConvertTo-Json -Compress)" }
            if ($assaults) { Write-Host "Assaults: $($assaults | ConvertTo-Json -Compress)" }
        }

        "enable-exceptions" {
            Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/enable" | Out-Null
            $payload = @{
                level                 = $Level
                exceptionsActive      = $true
                latencyActive         = $false
                killApplicationActive = $false
            }
            $result = Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/assaults" -Body $payload
            if ($result) { Write-Host "Exception assault ENABLED (level=$Level): $($result | ConvertTo-Json -Compress)" -ForegroundColor Yellow }
        }

        "enable-latency" {
            Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/enable" | Out-Null
            $payload = @{
                level                 = $Level
                exceptionsActive      = $false
                latencyActive         = $true
                latencyRangeStart     = $LatencyMinMs
                latencyRangeEnd       = $LatencyMaxMs
                killApplicationActive = $false
            }
            $result = Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/assaults" -Body $payload
            if ($result) { Write-Host "Latency assault ENABLED (${LatencyMinMs}-${LatencyMaxMs}ms, level=$Level)" -ForegroundColor Yellow }
        }

        "disable" {
            $payload = @{
                level                 = $Level
                exceptionsActive      = $false
                latencyActive         = $false
                killApplicationActive = $false
            }
            Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/assaults" -Body $payload | Out-Null
            Invoke-ChaosRequest -Method "POST" -Url "$baseUrl/actuator/chaosmonkey/disable" | Out-Null
            Write-Host "Chaos Monkey assaults DISABLED" -ForegroundColor Green
        }

        "observe" {
            $health = Invoke-ChaosRequest -Method "GET" -Url "$baseUrl/actuator/health"
            if ($health) {
                Write-Host "Health status: $($health.status)"
                if ($health.components.circuitBreakers) {
                    Write-Host "Circuit Breakers: $($health.components.circuitBreakers | ConvertTo-Json -Depth 5)"
                } else {
                    Write-Host "Circuit Breakers: (no circuitBreakers component reported)"
                }
            }
            try {
                $prom = (Invoke-WebRequest -Uri "$baseUrl/actuator/prometheus" -UseBasicParsing -TimeoutSec 10).Content
                $cbMetrics = $prom -split "`n" | Where-Object { $_ -match "^resilience4j_circuitbreaker_" -or $_ -match "^chaosmonkey_" }
                if ($cbMetrics) {
                    Write-Host "Prometheus metrics:"
                    $cbMetrics | Select-Object -First 20 | ForEach-Object { Write-Host "  $_" }
                } else {
                    Write-Host "No resilience4j_circuitbreaker_* or chaosmonkey_* metrics found yet."
                }
            } catch {
                Write-Warning "Failed to scrape $baseUrl/actuator/prometheus : $($_.Exception.Message)"
            }
        }
    }
}
