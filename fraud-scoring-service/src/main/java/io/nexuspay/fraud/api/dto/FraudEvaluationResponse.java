package io.nexuspay.fraud.api.dto;

import java.util.List;
import java.util.UUID;

public record FraudEvaluationResponse(
        boolean alertRaised,
        UUID alertId,
        UUID eventId,
        UUID transferId,
        int deterministicScore,
        Integer aiScore,
        int finalScore,
        String riskLevel,
        List<String> triggeredRules,
        String aiSummary,
        String modelUsed,
        boolean aiDegraded,
        boolean dryRun
) {
}
