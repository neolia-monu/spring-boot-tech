package io.nexuspay.fraud.ai;

public record AiAnomalyResult(
        int aiScore,
        String summary,
        String model,
        boolean degraded
) {
}
