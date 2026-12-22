package io.nexuspay.saga.api.dto;

import io.nexuspay.saga.domain.CrossBorderSagaEntity;
import io.nexuspay.saga.domain.SagaStepLogEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CrossBorderSagaResponse(
        UUID id,
        String idempotencyKey,
        UUID sourceAccountId,
        UUID destinationAccountId,
        BigDecimal amount,
        String sourceCurrency,
        String targetCurrency,
        String description,
        BigDecimal fxRate,
        BigDecimal convertedAmount,
        String fxQuoteId,
        String ledgerDebitRef,
        String ledgerRefundRef,
        String externalRailRef,
        String status,
        String currentStep,
        String failureReason,
        String correlationId,
        String traceParent,
        Instant createdAt,
        Instant updatedAt,
        List<SagaStepLogResponse> stepLogs
) {
    public static CrossBorderSagaResponse from(CrossBorderSagaEntity entity, List<SagaStepLogEntity> logs) {
        return new CrossBorderSagaResponse(
                entity.getId(),
                entity.getIdempotencyKey(),
                entity.getSourceAccountId(),
                entity.getDestinationAccountId(),
                entity.getAmount(),
                entity.getSourceCurrency(),
                entity.getTargetCurrency(),
                entity.getDescription(),
                entity.getFxRate(),
                entity.getConvertedAmount(),
                entity.getFxQuoteId(),
                entity.getLedgerDebitRef(),
                entity.getLedgerRefundRef(),
                entity.getExternalRailRef(),
                entity.getStatus().name(),
                entity.getCurrentStep(),
                entity.getFailureReason(),
                entity.getCorrelationId(),
                entity.getTraceParent(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                logs.stream().map(SagaStepLogResponse::from).toList()
        );
    }
}
