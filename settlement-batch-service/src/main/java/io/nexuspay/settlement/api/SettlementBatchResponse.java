package io.nexuspay.settlement.api;

import io.nexuspay.settlement.domain.SettlementBatch;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record SettlementBatchResponse(
        UUID id,
        LocalDate settlementDate,
        long jobExecutionId,
        String currency,
        int itemCount,
        BigDecimal totalAmount,
        int skippedCount,
        String status,
        Instant createdAt
) {
    public static SettlementBatchResponse from(SettlementBatch batch) {
        return new SettlementBatchResponse(
                batch.getId(),
                batch.getSettlementDate(),
                batch.getJobExecutionId(),
                batch.getCurrency(),
                batch.getItemCount(),
                batch.getTotalAmount(),
                batch.getSkippedCount(),
                batch.getStatus(),
                batch.getCreatedAt()
        );
    }
}
