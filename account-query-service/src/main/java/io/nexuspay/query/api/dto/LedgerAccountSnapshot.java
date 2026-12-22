package io.nexuspay.query.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LedgerAccountSnapshot(
        UUID id,
        String accountNumber,
        String ownerName,
        String currency,
        BigDecimal balance,
        String status,
        long version,
        Instant updatedAt
) {
}
