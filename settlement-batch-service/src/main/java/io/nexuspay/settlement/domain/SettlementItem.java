package io.nexuspay.settlement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "settlement_items")
public class SettlementItem {

    @Id
    private UUID id;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "transfer_id", nullable = false, unique = true)
    private UUID transferId;

    @Column(name = "transfer_reference", nullable = false, length = 128)
    private String transferReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "settled_at", nullable = false)
    private Instant settledAt;

    protected SettlementItem() {
    }

    public static SettlementItem of(UUID batchId, PendingSettlementTransfer transfer, Instant settledAt) {
        SettlementItem item = new SettlementItem();
        item.id = UUID.randomUUID();
        item.batchId = batchId;
        item.transferId = transfer.getId();
        item.transferReference = transfer.getTransferReference();
        item.amount = transfer.getAmount();
        item.currency = transfer.getCurrency();
        item.settledAt = settledAt;
        return item;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public String getTransferReference() {
        return transferReference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getSettledAt() {
        return settledAt;
    }
}
