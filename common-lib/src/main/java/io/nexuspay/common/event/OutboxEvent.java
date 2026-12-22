package io.nexuspay.common.event;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

public record OutboxEvent(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("aggregate_type") String aggregateType,
        @JsonProperty("aggregate_id") String aggregateId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("payload") String payload,
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("trace_parent") String traceParent,
        @JsonProperty("occurred_at") Instant occurredAt,
        @JsonProperty("status") OutboxStatus status
) {
    public enum OutboxStatus {
        PENDING,
        PUBLISHED,
        FAILED
    }

    public static OutboxEvent pending(
            UUID eventId,
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            String correlationId,
            String traceParent,
            Instant occurredAt
    ) {
        return new OutboxEvent(
                eventId,
                aggregateType,
                aggregateId,
                eventType,
                payload,
                correlationId,
                traceParent,
                occurredAt,
                OutboxStatus.PENDING
        );
    }
}
