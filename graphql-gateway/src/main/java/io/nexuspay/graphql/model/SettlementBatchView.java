package io.nexuspay.graphql.model;

public record SettlementBatchView(
        String id,
        String settlementDate,
        long jobExecutionId,
        String currency,
        int itemCount,
        String totalAmount,
        int skippedCount,
        String status,
        String createdAt
) {
}
