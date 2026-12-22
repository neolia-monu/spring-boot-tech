package io.nexuspay.query.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transfer_history_projections")
public class TransferHistoryProjectionEntity {

    @Id
    private UUID id;

    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "counterparty_account_id", nullable = false)
    private UUID counterpartyAccountId;

    @Column(name = "direction", nullable = false, length = 16)
    private String direction;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected TransferHistoryProjectionEntity() {
    }

    public static TransferHistoryProjectionEntity of(
            UUID id,
            UUID transferId,
            UUID accountId,
            UUID counterpartyAccountId,
            String direction,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            String description,
            String correlationId,
            Instant occurredAt
    ) {
        TransferHistoryProjectionEntity entity = new TransferHistoryProjectionEntity();
        entity.id = id;
        entity.transferId = transferId;
        entity.accountId = accountId;
        entity.counterpartyAccountId = counterpartyAccountId;
        entity.direction = direction;
        entity.amount = amount.setScale(4, RoundingMode.HALF_UP);
        entity.currency = currency.toUpperCase();
        entity.balanceAfter = balanceAfter.setScale(4, RoundingMode.HALF_UP);
        entity.description = description;
        entity.correlationId = correlationId;
        entity.occurredAt = occurredAt;
        return entity;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getCounterpartyAccountId() {
        return counterpartyAccountId;
    }

    public String getDirection() {
        return direction;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public String getDescription() {
        return description;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
