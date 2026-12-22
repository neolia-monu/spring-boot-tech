package io.nexuspay.settlement.service;

import java.math.BigDecimal;

public record ClearingHouseResponse(
        String reference,
        BigDecimal amount,
        String currency,
        boolean accepted,
        String status,
        boolean fallbackUsed
) {
}
