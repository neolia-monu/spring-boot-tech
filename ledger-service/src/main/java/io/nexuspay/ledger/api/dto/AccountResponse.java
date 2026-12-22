package io.nexuspay.ledger.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        String accountNumber,
        String ownerName,
        String currency,
        BigDecimal balance,
        String status,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
