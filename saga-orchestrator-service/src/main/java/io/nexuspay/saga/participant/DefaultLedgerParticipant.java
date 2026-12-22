package io.nexuspay.saga.participant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class DefaultLedgerParticipant implements LedgerParticipant {

    private static final Logger log = LoggerFactory.getLogger(DefaultLedgerParticipant.class);

    @Override
    public String debit(
            UUID sagaId,
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            String simulateFailureStep
    ) {
        if ("DEBIT_SOURCE_LEDGER".equalsIgnoreCase(simulateFailureStep)) {
            throw new IllegalStateException("Simulated source ledger debit failure");
        }
        String ref = "ldg-debit-" + sagaId.toString().substring(0, 8);
        log.info("Debited {} {} from {} (saga={}, key={}, ref={})", amount, currency, sourceAccountId, sagaId, idempotencyKey, ref);
        return ref;
    }

    @Override
    public String refund(
            UUID sagaId,
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        String ref = "ldg-refund-" + sagaId.toString().substring(0, 8);
        log.info("Refunded {} {} to {} (saga={}, key={}, ref={})", amount, currency, sourceAccountId, sagaId, idempotencyKey, ref);
        return ref;
    }
}
