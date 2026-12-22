package io.nexuspay.graphql.model;

public record StatementEntryView(
        String id,
        String transferId,
        String counterpartyAccountId,
        String direction,
        String amount,
        String currency,
        String balanceAfter,
        String description,
        String correlationId,
        String occurredAt
) {
}
