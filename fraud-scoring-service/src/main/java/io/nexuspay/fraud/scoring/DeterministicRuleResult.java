package io.nexuspay.fraud.scoring;

import java.util.List;

public record DeterministicRuleResult(
        int score,
        List<String> triggeredRules
) {
}
