package io.nexuspay.status.model;

import java.util.Map;

public record ComponentHealth(
        String name,
        HealthStatus status,
        Map<String, Object> details
) {
}
