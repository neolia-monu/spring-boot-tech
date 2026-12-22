package io.nexuspay.settlement.service;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class ClearingHouseClient {

    private static final Logger log = LoggerFactory.getLogger(ClearingHouseClient.class);

    private final ClearingHouseGateway gateway;

    public ClearingHouseClient(ClearingHouseGateway gateway) {
        this.gateway = gateway;
    }

    @CircuitBreaker(name = "clearingHouse", fallbackMethod = "fallbackSubmit")
    public ClearingHouseResponse submit(String reference, BigDecimal amount, String currency) {
        return gateway.submitTransfer(reference, amount, currency);
    }

    @SuppressWarnings("unused")
    private ClearingHouseResponse fallbackSubmit(
            String reference,
            BigDecimal amount,
            String currency,
            Throwable cause
    ) {
        log.warn("Clearing house fallback activated for ref={}: {}", reference, cause.getMessage());
        return new ClearingHouseResponse(reference, amount, currency, false, "QUEUED_FALLBACK", true);
    }
}
