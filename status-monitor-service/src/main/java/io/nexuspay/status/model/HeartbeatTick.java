package io.nexuspay.status.model;

import java.time.Instant;

public record HeartbeatTick(
        Instant checkedAt,
        HealthStatus status,
        long latencyMs,
        int httpStatus,
        String message
) {
}
