package io.nexuspay.query.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountBalanceResponse(
        UUID accountId,
        String accountNumber,
        String ownerName,
        String currency,
        BigDecimal balance,
        String status,
        long ledgerVersion,
        Instant updatedAt,
        boolean stale,
        String dataFreshness,
        String source
) {
    public AccountBalanceResponse withMetadata(boolean stale, String dataFreshness, String source) {
        return new AccountBalanceResponse(
                accountId, accountNumber, ownerName, currency, balance, status,
                ledgerVersion, updatedAt, stale, dataFreshness, source
        );
    }
}
