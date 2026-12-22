package io.nexuspay.fraud.ai;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import io.nexuspay.fraud.scoring.DeterministicRuleResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiAnomalyEvaluatorTest {

    @Test
    void heuristicChatModelScoresSuspiciousTransferHigherThanCleanTransfer() {
        HeuristicFraudChatModel model = new HeuristicFraudChatModel(JsonMapper.builder().build());
        ChatClient chatClient = ChatClient.create(model);
        AiAnomalyEvaluator evaluator = new AiAnomalyEvaluator(chatClient, JsonMapper.builder().build());

        FraudEvaluationRequest clean = request(new BigDecimal("42.00"), "Lunch reimbursement");
        AiAnomalyResult cleanResult = evaluator.evaluate(clean, new DeterministicRuleResult(0, List.of()), 0, false);

        FraudEvaluationRequest suspicious = request(new BigDecimal("25000.00"), "urgent-wire shell payment");
        AiAnomalyResult suspiciousResult = evaluator.evaluate(
                suspicious,
                new DeterministicRuleResult(90, List.of("HIGH_VALUE", "FLAGGED_KEYWORD")),
                4,
                true
        );

        assertThat(cleanResult.degraded()).isFalse();
        assertThat(cleanResult.model()).isEqualTo("heuristic-fraud-v1");
        assertThat(cleanResult.aiScore()).isLessThan(30);

        assertThat(suspiciousResult.degraded()).isFalse();
        assertThat(suspiciousResult.aiScore()).isGreaterThanOrEqualTo(75);
        assertThat(suspiciousResult.summary()).isNotBlank();
    }

    @Test
    void malformedAiResponsePropagatesSoCircuitBreakerCanTripToOpen() {
        ChatModel brokenJsonModel = prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage("not valid json"))));
        AiAnomalyEvaluator evaluator = new AiAnomalyEvaluator(ChatClient.create(brokenJsonModel), JsonMapper.builder().build());

        FraudEvaluationRequest req = request(new BigDecimal("15000.00"), "High value");
        DeterministicRuleResult deterministic = new DeterministicRuleResult(40, List.of("HIGH_VALUE"));

        assertThatThrownBy(() -> evaluator.evaluate(req, deterministic, 0, false))
                .isInstanceOf(RuntimeException.class);

        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(3)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50)
                .build());
        CircuitBreaker cb = registry.circuitBreaker("fraudAiModel");

        for (int i = 0; i < 3; i++) {
            AiAnomalyResult res;
            try {
                res = cb.executeSupplier(() -> evaluator.evaluate(req, deterministic, 0, false));
            } catch (Throwable ex) {
                res = evaluator.evaluateFallback(req, deterministic, 0, false, ex);
            }
            assertThat(res.degraded()).isTrue();
            assertThat(res.aiScore()).isEqualTo(40);
            assertThat(res.model()).isEqualTo("deterministic-fallback");
        }
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    void circuitBreakerFallbackReturnsDeterministicScoreWhenModelThrows() {
        ChatModel failingModel = prompt -> {
            throw new IllegalStateException("LLM upstream timeout");
        };
        AiAnomalyEvaluator evaluator = new AiAnomalyEvaluator(ChatClient.create(failingModel), JsonMapper.builder().build());
        FraudEvaluationRequest req = request(new BigDecimal("12000.00"), "urgent-wire");
        DeterministicRuleResult deterministic = new DeterministicRuleResult(90, List.of("HIGH_VALUE", "FLAGGED_KEYWORD"));

        assertThatThrownBy(() -> evaluator.evaluate(req, deterministic, 1, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LLM upstream timeout");

        AiAnomalyResult fallback = evaluator.evaluateFallback(req, deterministic, 1, false, new IllegalStateException("boom"));

        assertThat(fallback.degraded()).isTrue();
        assertThat(fallback.aiScore()).isEqualTo(90);
        assertThat(fallback.model()).isEqualTo("deterministic-fallback");
        assertThat(fallback.summary()).contains("deterministic");
    }

    private static FraudEvaluationRequest request(BigDecimal amount, String desc) {
        return new FraudEvaluationRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                amount,
                "USD",
                desc,
                "Alice",
                "Bob",
                Instant.now()
        );
    }
}
