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
@Table(name = "settlement_batches")
public class SettlementBatch {

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    private UUID id;

    @Column(name = "settlement_date", nullable = false)
    private LocalDate settlementDate;

    @Column(name = "job_execution_id", nullable = false)
    private long jobExecutionId;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "item_count", nullable = false)
    private int itemCount;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "skipped_count", nullable = false)
    private int skippedCount;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SettlementBatch() {
    }

    public static SettlementBatch create(LocalDate settlementDate, long jobExecutionId, String currency) {
        SettlementBatch batch = new SettlementBatch();
        batch.id = UUID.randomUUID();
        batch.settlementDate = settlementDate;
        batch.jobExecutionId = jobExecutionId;
        batch.currency = currency;
        batch.itemCount = 0;
        batch.totalAmount = BigDecimal.ZERO;
        batch.skippedCount = 0;
        batch.status = STATUS_COMPLETED;
        batch.createdAt = Instant.now();
        return batch;
    }

    public void addItem(BigDecimal amount) {
        this.itemCount += 1;
        this.totalAmount = this.totalAmount.add(amount);
    }

    public void updateCompletion(int skippedCount, String status) {
        this.skippedCount = skippedCount;
        this.status = status;
    }

    public UUID getId() {
        return id;
    }

    public LocalDate getSettlementDate() {
        return settlementDate;
    }

    public long getJobExecutionId() {
        return jobExecutionId;
    }

    public String getCurrency() {
        return currency;
    }

    public int getItemCount() {
        return itemCount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public String getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
