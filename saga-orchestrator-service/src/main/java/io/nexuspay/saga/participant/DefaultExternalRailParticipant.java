package io.nexuspay.saga.participant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class DefaultExternalRailParticipant implements ExternalRailParticipant {

    private static final Logger log = LoggerFactory.getLogger(DefaultExternalRailParticipant.class);

    @Override
    public String clear(
            UUID sagaId,
            UUID destinationAccountId,
            BigDecimal convertedAmount,
            String targetCurrency,
            String fxQuoteId,
            String simulateFailureStep
    ) {
        if ("CLEAR_EXTERNAL_RAIL".equalsIgnoreCase(simulateFailureStep)) {
            throw new IllegalStateException("Simulated external clearing rail failure");
        }
        String ref = "rail-" + sagaId.toString().substring(0, 8);
        log.info("Cleared {} {} to {} via external rail (saga={}, quote={}, ref={})",
                convertedAmount, targetCurrency, destinationAccountId, sagaId, fxQuoteId, ref);
        return ref;
    }

    @Override
    public void cancel(String externalRailRef, UUID sagaId) {
        log.info("Cancelled external rail settlement {} for saga {}", externalRailRef, sagaId);
    }
}
