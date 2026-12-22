package io.nexuspay.ledger.api.dto;

public record TransferResult(
        int responseStatus,
        String rawResponseBody,
        boolean replayed
) {
}
