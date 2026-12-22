package io.nexuspay.status.model;

import java.time.Instant;
import java.util.List;

public record PlatformSummary(
        PlatformStatus overallStatus,
        int totalServices,
        int upCount,
        int degradedCount,
        int downCount,
        int unknownCount,
        double uptimePercent,
        double avgLatencyMs,
        Instant lastPolledAt,
        int activeIncidents,
        long pollIntervalSeconds,
        List<String> tiers
) {
}
