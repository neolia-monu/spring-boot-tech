package io.nexuspay.saga.participant;

import java.math.BigDecimal;
import java.util.UUID;

public interface ExternalRailParticipant {

    String clear(
            UUID sagaId,
            UUID destinationAccountId,
            BigDecimal convertedAmount,
            String targetCurrency,
            String fxQuoteId,
            String simulateFailureStep
    );

    void cancel(String externalRailRef, UUID sagaId);
}
