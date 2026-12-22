package io.nexuspay.saga.participant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;

@Component
public class DefaultFxQuoteParticipant implements FxQuoteParticipant {

    private static final Logger log = LoggerFactory.getLogger(DefaultFxQuoteParticipant.class);

    private static final Map<String, BigDecimal> RATES = Map.of(
            "USD->EUR", new BigDecimal("0.920000"),
            "USD->GBP", new BigDecimal("0.790000"),
            "USD->JPY", new BigDecimal("150.000000"),
            "EUR->USD", new BigDecimal("1.087000"),
            "GBP->USD", new BigDecimal("1.265800")
    );

    @Override
    public FxQuoteResult reserveQuote(
            UUID sagaId,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal amount,
            String simulateFailureStep
    ) {
        if ("RESERVE_FX_QUOTE".equalsIgnoreCase(simulateFailureStep)) {
            throw new IllegalStateException("Simulated FX quote reservation failure");
        }
        String pair = sourceCurrency.toUpperCase() + "->" + targetCurrency.toUpperCase();
        BigDecimal rate = sourceCurrency.equalsIgnoreCase(targetCurrency)
                ? BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP)
                : RATES.getOrDefault(pair, new BigDecimal("1.000000"));
        BigDecimal converted = amount.multiply(rate).setScale(4, RoundingMode.HALF_UP);
        String quoteId = "fx-" + sagaId.toString().substring(0, 8);
        return new FxQuoteResult(quoteId, rate, converted);
    }

    @Override
    public void releaseQuote(String quoteId, UUID sagaId) {
        log.info("Released FX quote {} for saga {}", quoteId, sagaId);
    }
}
