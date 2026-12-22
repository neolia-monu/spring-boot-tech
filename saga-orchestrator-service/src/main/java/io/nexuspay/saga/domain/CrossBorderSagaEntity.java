package io.nexuspay.saga.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cross_border_sagas")
public class CrossBorderSagaEntity {

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "source_account_id", nullable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_account_id", nullable = false)
    private UUID destinationAccountId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "source_currency", nullable = false, length = 10)
    private String sourceCurrency;

    @Column(name = "target_currency", nullable = false, length = 10)
    private String targetCurrency;

    @Column(length = 500)
    private String description;

    @Column(name = "fx_rate", precision = 19, scale = 6)
    private BigDecimal fxRate;

    @Column(name = "converted_amount", precision = 19, scale = 4)
    private BigDecimal convertedAmount;

    @Column(name = "fx_quote_id", length = 128)
    private String fxQuoteId;

    @Column(name = "ledger_debit_ref", length = 128)
    private String ledgerDebitRef;

    @Column(name = "ledger_refund_ref", length = 128)
    private String ledgerRefundRef;

    @Column(name = "external_rail_ref", length = 128)
    private String externalRailRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SagaStatus status;

    @Column(name = "current_step", nullable = false, length = 64)
    private String currentStep;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "trace_parent", length = 256)
    private String traceParent;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CrossBorderSagaEntity() {
    }

    public CrossBorderSagaEntity(
            UUID id,
            String idempotencyKey,
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String sourceCurrency,
            String targetCurrency,
            String description,
            String correlationId,
            String traceParent,
            Instant now
    ) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.sourceCurrency = sourceCurrency;
        this.targetCurrency = targetCurrency;
        this.description = description;
        this.status = SagaStatus.STARTED;
        this.currentStep = "STARTED";
        this.correlationId = correlationId;
        this.traceParent = traceParent;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void recordFxQuote(String quoteId, BigDecimal rate, BigDecimal converted) {
        this.fxQuoteId = quoteId;
        this.fxRate = rate;
        this.convertedAmount = converted;
        this.status = SagaStatus.IN_PROGRESS;
        this.currentStep = "RESERVE_FX_QUOTE";
        this.updatedAt = Instant.now();
    }

    public void recordLedgerDebit(String debitRef) {
        this.ledgerDebitRef = debitRef;
        this.currentStep = "DEBIT_SOURCE_LEDGER";
        this.updatedAt = Instant.now();
    }

    public void recordExternalRailCleared(String railRef) {
        this.externalRailRef = railRef;
        this.currentStep = "CLEAR_EXTERNAL_RAIL";
        this.updatedAt = Instant.now();
    }

    public void markCompleted() {
        this.status = SagaStatus.COMPLETED;
        this.currentStep = "COMPLETE_SETTLEMENT";
        this.updatedAt = Instant.now();
    }

    public void markCompensating(String failedStep, String reason) {
        this.status = SagaStatus.COMPENSATING;
        this.currentStep = failedStep;
        this.failureReason = truncate(reason, 1000);
        this.updatedAt = Instant.now();
    }

    public void recordLedgerRefund(String refundRef) {
        this.ledgerRefundRef = refundRef;
        this.updatedAt = Instant.now();
    }

    public void markCompensated() {
        this.status = SagaStatus.COMPENSATED;
        this.currentStep = "COMPENSATED";
        this.updatedAt = Instant.now();
    }

    public void markCompensationFailed(String reason) {
        this.status = SagaStatus.COMPENSATION_FAILED;
        this.failureReason = truncate(reason, 1000);
        this.updatedAt = Instant.now();
    }

    private String truncate(String val, int max) {
        return val == null || val.length() <= max ? val : val.substring(0, max);
    }

    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getSourceAccountId() { return sourceAccountId; }
    public UUID getDestinationAccountId() { return destinationAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getSourceCurrency() { return sourceCurrency; }
    public String getTargetCurrency() { return targetCurrency; }
    public String getDescription() { return description; }
    public BigDecimal getFxRate() { return fxRate; }
    public BigDecimal getConvertedAmount() { return convertedAmount; }
    public String getFxQuoteId() { return fxQuoteId; }
    public String getLedgerDebitRef() { return ledgerDebitRef; }
    public String getLedgerRefundRef() { return ledgerRefundRef; }
    public String getExternalRailRef() { return externalRailRef; }
    public SagaStatus getStatus() { return status; }
    public String getCurrentStep() { return currentStep; }
    public String getFailureReason() { return failureReason; }
    public String getCorrelationId() { return correlationId; }
    public String getTraceParent() { return traceParent; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
