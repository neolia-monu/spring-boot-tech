package io.nexuspay.settlement.api;

import java.time.LocalDate;

public record SettlementExecutionResponse(
        long executionId,
        String jobName,
        LocalDate settlementDate,
        String status,
        String exitStatus,
        long readCount,
        long writeCount,
        long skipCount
) {
}
