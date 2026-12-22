package io.nexuspay.ledger.api.dto;

import io.nexuspay.ledger.domain.EntryType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TransferResponse(
        UUID transferId,
        UUID sourceAccountId,
        UUID destinationAccountId,
        BigDecimal amount,
        String currency,
        String description,
        String status,
        String idempotencyKey,
        String correlationId,
        Instant createdAt,
        List<LedgerEntryResponse> entries
) {
    public record LedgerEntryResponse(
            UUID id,
            UUID accountId,
            EntryType entryType,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            Instant createdAt
    ) {
    }
}
