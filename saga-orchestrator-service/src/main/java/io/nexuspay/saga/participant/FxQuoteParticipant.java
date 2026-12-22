package io.nexuspay.saga.participant;

import java.math.BigDecimal;
import java.util.UUID;

public interface FxQuoteParticipant {

    FxQuoteResult reserveQuote(
            UUID sagaId,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal amount,
            String simulateFailureStep
    );

    void releaseQuote(String quoteId, UUID sagaId);
}
