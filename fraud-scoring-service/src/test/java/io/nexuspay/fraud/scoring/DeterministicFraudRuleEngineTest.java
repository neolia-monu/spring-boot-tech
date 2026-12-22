package io.nexuspay.fraud.scoring;

import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicFraudRuleEngineTest {

    private final DeterministicFraudRuleEngine engine = new DeterministicFraudRuleEngine(new FraudScoringProperties());

    @Test
    void lowValueNormalTransferScoresZero() {
        FraudEvaluationRequest req = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("49.99"), "Coffee shop payment");
        DeterministicRuleResult result = engine.evaluate(req, 0, false);

        assertThat(result.score()).isZero();
        assertThat(result.triggeredRules()).isEmpty();
    }

    @Test
    void highValueTransferTriggersRule() {
        FraudEvaluationRequest req = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10000.00"), "Quarterly invoice");
        DeterministicRuleResult result = engine.evaluate(req, 0, false);

        assertThat(result.score()).isEqualTo(40);
        assertThat(result.triggeredRules()).containsExactly("HIGH_VALUE");
    }

    @Test
    void flaggedKeywordsTriggerRuleCaseInsensitively() {
        for (String keyword : new String[]{"Sanctioned entity", "urgent-wire transfer", "Offshore shell corp"}) {
            FraudEvaluationRequest req = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("250.00"), keyword);
            DeterministicRuleResult result = engine.evaluate(req, 0, false);

            assertThat(result.score()).isGreaterThanOrEqualTo(50);
            assertThat(result.triggeredRules()).contains("FLAGGED_KEYWORD");
        }
    }

    @Test
    void selfTransferAndRoundTripTriggerRule() {
        UUID sameId = UUID.randomUUID();
        FraudEvaluationRequest selfTransfer = request(sameId, sameId, new BigDecimal("500.00"), "Internal move");
        DeterministicRuleResult selfResult = engine.evaluate(selfTransfer, 0, false);
        assertThat(selfResult.score()).isEqualTo(35);
        assertThat(selfResult.triggeredRules()).containsExactly("SELF_OR_ROUND_TRIP");

        FraudEvaluationRequest roundTrip = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("500.00"), "Bounce");
        DeterministicRuleResult roundTripResult = engine.evaluate(roundTrip, 0, true);
        assertThat(roundTripResult.score()).isEqualTo(35);
        assertThat(roundTripResult.triggeredRules()).containsExactly("SELF_OR_ROUND_TRIP");
    }

    @Test
    void velocitySpikeTriggersRuleAndCombinedScoreClampsAt100() {
        UUID same = UUID.randomUUID();
        FraudEvaluationRequest req = request(same, same, new BigDecimal("25000.00"), "urgent-wire to sanctioned shell");

        DeterministicRuleResult result = engine.evaluate(req, 3, true);
        assertThat(result.score()).isEqualTo(100);
        assertThat(result.triggeredRules())
                .containsExactlyInAnyOrder("HIGH_VALUE", "FLAGGED_KEYWORD", "SELF_OR_ROUND_TRIP", "VELOCITY_SPIKE");
    }

    private FraudEvaluationRequest request(UUID src, UUID dst, BigDecimal amount, String desc) {
        return new FraudEvaluationRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                src,
                dst,
                amount,
                "USD",
                desc,
                "Alice",
                "Bob",
                Instant.now()
        );
    }
}
