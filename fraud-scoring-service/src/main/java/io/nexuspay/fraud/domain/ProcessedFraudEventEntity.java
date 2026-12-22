package io.nexuspay.fraud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processed_fraud_events")
public class ProcessedFraudEventEntity {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(nullable = false, length = 128)
    private String topic;

    @Column(name = "source_account_id")
    private UUID sourceAccountId;

    @Column(name = "destination_account_id")
    private UUID destinationAccountId;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedFraudEventEntity() {
    }

    public ProcessedFraudEventEntity(
            UUID eventId,
            String eventType,
            String topic,
            UUID sourceAccountId,
            UUID destinationAccountId,
            Integer riskScore,
            String correlationId,
            Instant processedAt
    ) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.topic = topic;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.riskScore = riskScore;
        this.correlationId = correlationId;
        this.processedAt = processedAt;
    }

    public UUID getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public String getTopic() { return topic; }
    public UUID getSourceAccountId() { return sourceAccountId; }
    public UUID getDestinationAccountId() { return destinationAccountId; }
    public Integer getRiskScore() { return riskScore; }
    public String getCorrelationId() { return correlationId; }
    public Instant getProcessedAt() { return processedAt; }
}
