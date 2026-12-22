package io.nexuspay.settlement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "pending_settlement_transfers")
public class PendingSettlementTransfer {

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_SETTLED = "SETTLED";
    public static final String STATUS_FAILED_VALIDATION = "FAILED_VALIDATION";

    @Id
    private UUID id;

    @Column(name = "transfer_reference", nullable = false, unique = true, length = 128)
    private String transferReference;

    @Column(name = "source_account_id", nullable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_account_id", nullable = false)
    private UUID destinationAccountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "settlement_date", nullable = false)
    private LocalDate settlementDate;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PendingSettlementTransfer() {
    }

    public static PendingSettlementTransfer pending(
            UUID id,
            String transferReference,
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            LocalDate settlementDate
    ) {
        PendingSettlementTransfer transfer = new PendingSettlementTransfer();
        transfer.id = id;
        transfer.transferReference = transferReference;
        transfer.sourceAccountId = sourceAccountId;
        transfer.destinationAccountId = destinationAccountId;
        transfer.amount = amount;
        transfer.currency = currency;
        transfer.settlementDate = settlementDate;
        transfer.status = STATUS_COMPLETED;
        transfer.createdAt = Instant.now();
        return transfer;
    }

    public void markSettled(Instant settledAt) {
        this.status = STATUS_SETTLED;
        this.settledAt = settledAt;
    }

    public UUID getId() {
        return id;
    }

    public String getTransferReference() {
        return transferReference;
    }

    public UUID getSourceAccountId() {
        return sourceAccountId;
    }

    public UUID getDestinationAccountId() {
        return destinationAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getSettlementDate() {
        return settlementDate;
    }

    public String getStatus() {
        return status;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
