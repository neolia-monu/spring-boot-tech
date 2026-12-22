package io.nexuspay.status.model;

import java.time.Instant;
import java.util.List;

public record ServiceStatusSnapshot(
        String id,
        String name,
        String tier,
        String url,
        String description,
        HealthStatus status,
        int httpStatus,
        long lastLatencyMs,
        double avgLatencyMs,
        long p95LatencyMs,
        double uptimePercent,
        int consecutiveFailures,
        Instant lastCheckedAt,
        Instant lastChangedAt,
        String lastMessage,
        List<ComponentHealth> components,
        List<HeartbeatTick> history
) {
}
