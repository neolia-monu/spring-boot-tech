package io.nexuspay.settlement.batch;

import io.nexuspay.settlement.config.SettlementProperties;
import io.nexuspay.settlement.domain.PendingSettlementTransfer;
import io.nexuspay.settlement.exception.InvalidSettlementException;
import org.springframework.batch.infrastructure.item.ItemProcessor;

import java.math.BigDecimal;

public class SettlementItemProcessor implements ItemProcessor<PendingSettlementTransfer, PendingSettlementTransfer> {

    private final SettlementProperties properties;

    public SettlementItemProcessor(SettlementProperties properties) {
        this.properties = properties;
    }

    @Override
    public PendingSettlementTransfer process(PendingSettlementTransfer item) {
        if (item.getAmount() == null || item.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidSettlementException(
                    "Settlement amount must be positive for transfer " + item.getTransferReference());
        }

        String expectedCurrency = properties.getCurrency();
        if (item.getCurrency() == null || !item.getCurrency().equalsIgnoreCase(expectedCurrency)) {
            throw new InvalidSettlementException(
                    "Currency mismatch for transfer " + item.getTransferReference()
                            + ": expected " + expectedCurrency + " but got " + item.getCurrency());
        }

        BigDecimal dailyLimit = properties.getDailyLimitAmount();
        if (dailyLimit != null && item.getAmount().compareTo(dailyLimit) > 0) {
            throw new InvalidSettlementException(
                    "Amount " + item.getAmount() + " exceeds daily limit " + dailyLimit
                            + " for transfer " + item.getTransferReference());
        }

        return item;
    }
}
