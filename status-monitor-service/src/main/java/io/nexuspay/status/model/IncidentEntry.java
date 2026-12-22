package io.nexuspay.status.model;

import java.time.Instant;

public record IncidentEntry(
        String id,
        String serviceId,
        String serviceName,
        String tier,
        HealthStatus previousStatus,
        HealthStatus newStatus,
        IncidentSeverity severity,
        Instant timestamp,
        Long durationSeconds,
        String message
) {
}
