package io.nexuspay.saga.participant;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Resilience boundary around external clearing rail calls combining Spring Boot 4 native
 * {@link Retryable} (Spring Framework 7) with Resilience4j {@link CircuitBreaker}.
 */
@Service
public class ResilientExternalRailGateway {

    private final ExternalRailParticipant externalRailParticipant;

    public ResilientExternalRailGateway(ExternalRailParticipant externalRailParticipant) {
        this.externalRailParticipant = externalRailParticipant;
    }

    @Retryable(maxRetries = 2, delay = 50, multiplier = 2.0, jitter = 10)
    @CircuitBreaker(name = "externalRail")
    public String clearWithResilience(
            UUID sagaId,
            UUID destinationAccountId,
            BigDecimal convertedAmount,
            String targetCurrency,
            String fxQuoteId,
            String simulateFailureStep
    ) {
        return externalRailParticipant.clear(
                sagaId, destinationAccountId, convertedAmount, targetCurrency, fxQuoteId, simulateFailureStep
        );
    }

    public void cancelRail(String externalRailRef, UUID sagaId) {
        externalRailParticipant.cancel(externalRailRef, sagaId);
    }
}
