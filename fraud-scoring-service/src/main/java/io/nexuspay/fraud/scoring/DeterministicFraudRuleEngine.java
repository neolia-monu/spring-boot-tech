package io.nexuspay.fraud.scoring;

import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class DeterministicFraudRuleEngine {

    private final FraudScoringProperties properties;
    private final Pattern flaggedPattern;

    public DeterministicFraudRuleEngine(FraudScoringProperties properties) {
        this.properties = properties;
        this.flaggedPattern = Pattern.compile(properties.getFlaggedPattern());
    }

    public DeterministicRuleResult evaluate(
            FraudEvaluationRequest request,
            long recentSourceTransfers,
            boolean reverseTransferSeen
    ) {
        int score = 0;
        List<String> rules = new ArrayList<>();

        if (request.amount() != null && request.amount().compareTo(properties.getHighValueThreshold()) >= 0) {
            score += 40;
            rules.add("HIGH_VALUE");
        }

        String textToScan = String.join(" ",
                nullSafe(request.description()),
                nullSafe(request.sourceOwnerName()),
                nullSafe(request.destinationOwnerName())
        );
        if (flaggedPattern.matcher(textToScan).find()) {
            score += 50;
            rules.add("FLAGGED_KEYWORD");
        }

        boolean selfTransfer = request.sourceAccountId() != null
                && request.sourceAccountId().equals(request.destinationAccountId());
        if (selfTransfer || reverseTransferSeen) {
            score += 35;
            rules.add("SELF_OR_ROUND_TRIP");
        }

        if (recentSourceTransfers + 1 >= properties.getVelocitySpikeCount()) {
            score += 30;
            rules.add("VELOCITY_SPIKE");
        }

        return new DeterministicRuleResult(Math.min(100, score), List.copyOf(rules));
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
