package io.nexuspay.fraud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fraud_alerts")
public class FraudAlertEntity {

    @Id
    private UUID id;

    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(name = "source_account_id")
    private UUID sourceAccountId;

    @Column(name = "destination_account_id")
    private UUID destinationAccountId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 10)
    private String currency;

    @Column(length = 500)
    private String description;

    @Column(name = "deterministic_score", nullable = false)
    private int deterministicScore;

    @Column(name = "ai_score")
    private Integer aiScore;

    @Column(name = "final_score", nullable = false)
    private int finalScore;

    @Column(name = "risk_level", nullable = false, length = 20)
    private String riskLevel;

    @Column(name = "triggered_rules", length = 500)
    private String triggeredRules;

    @Column(name = "ai_summary", length = 1000)
    private String aiSummary;

    @Column(name = "model_used", nullable = false, length = 100)
    private String modelUsed;

    @Column(name = "ai_degraded", nullable = false)
    private boolean aiDegraded;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "trace_parent", length = 256)
    private String traceParent;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected FraudAlertEntity() {
    }

    public FraudAlertEntity(
            UUID id,
            UUID eventId,
            UUID transferId,
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            String description,
            int deterministicScore,
            Integer aiScore,
            int finalScore,
            String riskLevel,
            String triggeredRules,
            String aiSummary,
            String modelUsed,
            boolean aiDegraded,
            String correlationId,
            String traceParent,
            Instant occurredAt,
            Instant createdAt
    ) {
        this.id = id;
        this.eventId = eventId;
        this.transferId = transferId;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.currency = currency;
        this.description = description;
        this.deterministicScore = deterministicScore;
        this.aiScore = aiScore;
        this.finalScore = finalScore;
        this.riskLevel = riskLevel;
        this.triggeredRules = triggeredRules;
        this.aiSummary = aiSummary;
        this.modelUsed = modelUsed;
        this.aiDegraded = aiDegraded;
        this.correlationId = correlationId;
        this.traceParent = traceParent;
        this.occurredAt = occurredAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public UUID getTransferId() { return transferId; }
    public UUID getSourceAccountId() { return sourceAccountId; }
    public UUID getDestinationAccountId() { return destinationAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getDescription() { return description; }
    public int getDeterministicScore() { return deterministicScore; }
    public Integer getAiScore() { return aiScore; }
    public int getFinalScore() { return finalScore; }
    public String getRiskLevel() { return riskLevel; }
    public String getTriggeredRules() { return triggeredRules; }
    public String getAiSummary() { return aiSummary; }
    public String getModelUsed() { return modelUsed; }
    public boolean isAiDegraded() { return aiDegraded; }
    public String getCorrelationId() { return correlationId; }
    public String getTraceParent() { return traceParent; }
    public Instant getOccurredAt() { return occurredAt; }
    public Instant getCreatedAt() { return createdAt; }
}
