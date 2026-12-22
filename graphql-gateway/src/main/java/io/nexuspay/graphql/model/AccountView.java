package io.nexuspay.graphql.model;

public record AccountView(
        String id,
        String accountNumber,
        String ownerName,
        String currency,
        String balance,
        String status,
        long ledgerVersion,
        String updatedAt,
        boolean stale,
        String dataFreshness,
        String source
) {
    public static final String FALLBACK_FRESHNESS = "CIRCUIT_BREAKER_FALLBACK";
    public static final String FALLBACK_SOURCE = "circuit-breaker-fallback";

    public static AccountView degraded(String id) {
        return new AccountView(
                id,
                "UNAVAILABLE",
                "UNAVAILABLE",
                "USD",
                "0.0000",
                "DEGRADED",
                0L,
                null,
                true,
                FALLBACK_FRESHNESS,
                FALLBACK_SOURCE
        );
    }

    public boolean isFallback() {
        return FALLBACK_FRESHNESS.equals(dataFreshness);
    }
}
