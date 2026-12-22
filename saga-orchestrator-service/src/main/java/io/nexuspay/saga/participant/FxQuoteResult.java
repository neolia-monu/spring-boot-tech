package io.nexuspay.saga.participant;

import java.math.BigDecimal;

public record FxQuoteResult(
        String quoteId,
        BigDecimal fxRate,
        BigDecimal convertedAmount
) {
}
