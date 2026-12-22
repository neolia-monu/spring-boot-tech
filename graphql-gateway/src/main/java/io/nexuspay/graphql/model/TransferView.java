package io.nexuspay.graphql.model;

import java.util.List;

public record TransferView(
        String id,
        String sourceAccountId,
        String destinationAccountId,
        String amount,
        String currency,
        String description,
        String status,
        String idempotencyKey,
        String correlationId,
        String createdAt,
        List<LedgerEntryView> entries
) {
    public static final String DEGRADED_STATUS = "DEGRADED";

    public static TransferView degraded(String id) {
        return new TransferView(
                id,
                "",
                "",
                "0.0000",
                "USD",
                "Fallback: ledger-service unavailable",
                DEGRADED_STATUS,
                null,
                null,
                null,
                List.of()
        );
    }

    public boolean isDegraded() {
        return DEGRADED_STATUS.equals(status);
    }
}
