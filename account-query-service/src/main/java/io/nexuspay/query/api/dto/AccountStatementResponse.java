package io.nexuspay.query.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AccountStatementResponse(
        UUID accountId,
        String accountNumber,
        String ownerName,
        String currency,
        BigDecimal balance,
        long ledgerVersion,
        boolean stale,
        String dataFreshness,
        String source,
        List<StatementEntry> entries
) {
    public record StatementEntry(
            UUID id,
            UUID transferId,
            UUID counterpartyAccountId,
            String direction,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            String description,
            String correlationId,
            Instant occurredAt
    ) {
    }

    public AccountStatementResponse withMetadata(boolean stale, String dataFreshness, String source) {
        return new AccountStatementResponse(
                accountId, accountNumber, ownerName, currency, balance, ledgerVersion,
                stale, dataFreshness, source, entries
        );
    }
}
