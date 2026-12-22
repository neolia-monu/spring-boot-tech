package io.nexuspay.fraud.api.dto;

import io.nexuspay.fraud.domain.FraudAlertEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public record FraudAlertResponse(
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
        List<String> triggeredRules,
        String aiSummary,
        String modelUsed,
        boolean aiDegraded,
        String correlationId,
        String traceParent,
        Instant occurredAt,
        Instant createdAt
) {
    public static FraudAlertResponse from(FraudAlertEntity entity) {
        List<String> rules = entity.getTriggeredRules() == null || entity.getTriggeredRules().isBlank()
                ? List.of()
                : Arrays.stream(entity.getTriggeredRules().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        return new FraudAlertResponse(
                entity.getId(),
                entity.getEventId(),
                entity.getTransferId(),
                entity.getSourceAccountId(),
                entity.getDestinationAccountId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getDescription(),
                entity.getDeterministicScore(),
                entity.getAiScore(),
                entity.getFinalScore(),
                entity.getRiskLevel(),
                rules,
                entity.getAiSummary(),
                entity.getModelUsed(),
                entity.isAiDegraded(),
                entity.getCorrelationId(),
                entity.getTraceParent(),
                entity.getOccurredAt(),
                entity.getCreatedAt()
        );
    }
}
