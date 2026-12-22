package io.nexuspay.status.model;

import java.util.Locale;

public enum HealthStatus {
    UP(1.0),
    DEGRADED(0.5),
    DOWN(0.0),
    UNKNOWN(0.0);

    private final double gaugeValue;

    HealthStatus(double gaugeValue) {
        this.gaugeValue = gaugeValue;
    }

    public double gaugeValue() {
        return gaugeValue;
    }

    public static HealthStatus fromActuatorStatus(String rawStatus, int httpStatus) {
        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
            return switch (normalized) {
                case "UP" -> {
                    if (httpStatus >= 200 && httpStatus < 300) {
                        yield UP;
                    }
                    yield httpStatus >= 500 ? DOWN : DEGRADED;
                }
                case "DEGRADED", "OUT_OF_SERVICE", "WARN", "WARNING" -> DEGRADED;
                case "DOWN" -> DOWN;
                case "UNKNOWN" -> httpStatus >= 500 ? DOWN : UNKNOWN;
                default -> httpStatus >= 500 ? DOWN : UNKNOWN;
            };
        }
        if (httpStatus >= 200 && httpStatus < 300) {
            return UP;
        }
        if (httpStatus >= 400 || httpStatus == 0) {
            return DOWN;
        }
        return UNKNOWN;
    }

    public static HealthStatus fromComponentStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return UNKNOWN;
        }
        return switch (rawStatus.trim().toUpperCase(Locale.ROOT)) {
            case "UP" -> UP;
            case "DEGRADED", "OUT_OF_SERVICE", "WARN", "WARNING" -> DEGRADED;
            case "DOWN" -> DOWN;
            default -> UNKNOWN;
        };
    }
}
