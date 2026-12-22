package io.nexuspay.graphql.model;

public record LedgerEntryView(
        String id,
        String accountId,
        String entryType,
        String amount,
        String currency,
        String balanceAfter,
        String createdAt
) {
}
