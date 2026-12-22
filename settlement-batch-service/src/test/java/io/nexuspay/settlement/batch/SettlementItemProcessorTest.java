package io.nexuspay.settlement.batch;

import io.nexuspay.settlement.config.SettlementProperties;
import io.nexuspay.settlement.domain.PendingSettlementTransfer;
import io.nexuspay.settlement.exception.InvalidSettlementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettlementItemProcessorTest {

    private SettlementItemProcessor processor;

    @BeforeEach
    void setUp() {
        SettlementProperties properties = new SettlementProperties();
        properties.setCurrency("USD");
        properties.setDailyLimitAmount(new BigDecimal("10000.00"));
        processor = new SettlementItemProcessor(properties);
    }

    @Test
    void acceptsValidTransferWithinDailyLimit() {
        PendingSettlementTransfer transfer = transfer(new BigDecimal("250.50"), "USD");

        PendingSettlementTransfer result = processor.process(transfer);

        assertThat(result).isNotNull();
        assertThat(result.getAmount()).isEqualByComparingTo("250.50");
        assertThat(result.getCurrency()).isEqualTo("USD");
    }

    @Test
    void rejectsZeroAmount() {
        PendingSettlementTransfer transfer = transfer(BigDecimal.ZERO, "USD");

        assertThatThrownBy(() -> processor.process(transfer))
                .isInstanceOf(InvalidSettlementException.class)
                .hasMessageContaining("positive");
    }

    @Test
    void rejectsNegativeAmount() {
        PendingSettlementTransfer transfer = transfer(new BigDecimal("-15.00"), "USD");

        assertThatThrownBy(() -> processor.process(transfer))
                .isInstanceOf(InvalidSettlementException.class)
                .hasMessageContaining("positive");
    }

    @Test
    void rejectsMismatchedCurrency() {
        PendingSettlementTransfer transfer = transfer(new BigDecimal("100.00"), "EUR");

        assertThatThrownBy(() -> processor.process(transfer))
                .isInstanceOf(InvalidSettlementException.class)
                .hasMessageContaining("Currency");
    }

    @Test
    void rejectsAmountExceedingDailyLimit() {
        PendingSettlementTransfer transfer = transfer(new BigDecimal("10000.01"), "USD");

        assertThatThrownBy(() -> processor.process(transfer))
                .isInstanceOf(InvalidSettlementException.class)
                .hasMessageContaining("daily limit");
    }

    @Test
    void acceptsAmountExactlyAtDailyLimit() {
        PendingSettlementTransfer transfer = transfer(new BigDecimal("10000.00"), "USD");

        PendingSettlementTransfer result = processor.process(transfer);

        assertThat(result).isNotNull();
    }

    @Test
    void rejectsNullAmount() {
        PendingSettlementTransfer transfer = transfer(null, "USD");

        assertThatThrownBy(() -> processor.process(transfer))
                .isInstanceOf(InvalidSettlementException.class)
                .hasMessageContaining("positive");
    }

    private PendingSettlementTransfer transfer(BigDecimal amount, String currency) {
        return PendingSettlementTransfer.pending(
                UUID.randomUUID(),
                "REF-" + UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                amount,
                currency,
                LocalDate.of(2026, 12, 22)
        );
    }
}
