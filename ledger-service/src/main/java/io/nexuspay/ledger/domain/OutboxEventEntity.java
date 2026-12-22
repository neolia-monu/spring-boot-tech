package io.nexuspay.ledger.domain;

import io.nexuspay.common.event.OutboxEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEventEntity {

    @Id
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "aggregate_type", nullable = false, length = 64)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 128)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "topic", nullable = false, length = 128)
    private String topic;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "correlation_id", length = 128)
    private String correlationId;

    @Column(name = "trace_parent", length = 256)
    private String traceParent;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OutboxEvent.OutboxStatus status;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    protected OutboxEventEntity() {
    }

    public static OutboxEventEntity pending(
            UUID eventId,
            String aggregateType,
            String aggregateId,
            String eventType,
            String topic,
            String payload,
            String correlationId,
            String traceParent,
            Instant occurredAt
    ) {
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.eventId = eventId;
        entity.aggregateType = aggregateType;
        entity.aggregateId = aggregateId;
        entity.eventType = eventType;
        entity.topic = topic;
        entity.payload = payload;
        entity.correlationId = correlationId;
        entity.traceParent = traceParent;
        entity.status = OutboxEvent.OutboxStatus.PENDING;
        entity.occurredAt = occurredAt;
        entity.retryCount = 0;
        return entity;
    }

    public void markPublished(Instant now) {
        this.status = OutboxEvent.OutboxStatus.PUBLISHED;
        this.publishedAt = now;
        this.lastError = null;
    }

    public void recordFailure(String errorMessage, int maxRetries) {
        this.retryCount++;
        this.lastError = errorMessage;
        if (this.retryCount >= maxRetries) {
            this.status = OutboxEvent.OutboxStatus.FAILED;
        }
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getTopic() {
        return topic;
    }

    public String getPayload() {
        return payload;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceParent() {
        return traceParent;
    }

    public OutboxEvent.OutboxStatus getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public String getLastError() {
        return lastError;
    }
}
