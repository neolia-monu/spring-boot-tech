package io.nexuspay.status.model;

public enum PlatformStatus {
    OPERATIONAL,
    DEGRADED,
    PARTIAL_OUTAGE,
    MAJOR_OUTAGE;

    public static PlatformStatus compute(int total, int degradedCount, int downCount, int unknownCount) {
        if (total <= 0) {
            return OPERATIONAL;
        }
        if (downCount >= Math.ceil(total / 2.0)) {
            return MAJOR_OUTAGE;
        }
        if (downCount > 0) {
            return PARTIAL_OUTAGE;
        }
        if (degradedCount > 0 || unknownCount > 0) {
            return DEGRADED;
        }
        return OPERATIONAL;
    }
}
