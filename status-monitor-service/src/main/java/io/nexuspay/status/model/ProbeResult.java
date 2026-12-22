package io.nexuspay.status.model;

import java.time.Instant;
import java.util.List;

public record ProbeResult(
        String serviceId,
        String serviceName,
        String tier,
        String url,
        HealthStatus status,
        int httpStatus,
        long latencyMs,
        Instant checkedAt,
        String message,
        List<ComponentHealth> components
) {
}
