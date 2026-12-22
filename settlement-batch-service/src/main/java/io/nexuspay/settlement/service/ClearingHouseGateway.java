package io.nexuspay.settlement.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Downstream clearing-house collaborator targeted by Chaos Monkey assaults under the
 * {@code chaos-monkey} profile so Resilience4j circuit breaking on {@link ClearingHouseClient}
 * can be exercised deterministically.
 */
@Service
public class ClearingHouseGateway {

    public ClearingHouseResponse submitTransfer(String reference, BigDecimal amount, String currency) {
        return new ClearingHouseResponse(reference, amount, currency, true, "CLEARED", false);
    }
}
