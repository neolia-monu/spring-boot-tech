package io.nexuspay.saga.api.dto;

import io.nexuspay.saga.domain.SagaStepLogEntity;

import java.time.Instant;
import java.util.UUID;

public record SagaStepLogResponse(
        UUID id,
        String stepName,
        String stepType,
        String status,
        String externalReference,
        String idempotencyKey,
        String detail,
        String correlationId,
        String traceParent,
        Instant executedAt
) {
    public static SagaStepLogResponse from(SagaStepLogEntity entity) {
        return new SagaStepLogResponse(
                entity.getId(),
                entity.getStepName(),
                entity.getStepType(),
                entity.getStatus(),
                entity.getExternalReference(),
                entity.getIdempotencyKey(),
                entity.getDetail(),
                entity.getCorrelationId(),
                entity.getTraceParent(),
                entity.getExecutedAt()
        );
    }
}
