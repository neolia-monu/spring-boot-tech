package io.nexuspay.saga.participant;

import java.math.BigDecimal;
import java.util.UUID;

public interface LedgerParticipant {

    String debit(
            UUID sagaId,
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            String simulateFailureStep
    );

    String refund(
            UUID sagaId,
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    );
}
