package io.nexuspay.fraud.ai;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import io.nexuspay.fraud.scoring.DeterministicRuleResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AiAnomalyEvaluator {

    private static final Logger log = LoggerFactory.getLogger(AiAnomalyEvaluator.class);
    private static final String SYSTEM_PROMPT = """
            You are a financial crime anomaly scoring model for NexusPay.
            Given JSON transaction features, respond ONLY with JSON:
            {"aiScore": <0-100 int>, "summary": "<concise rationale>", "model": "<model-name>"}.
            """;

    private final ChatClient chatClient;
    private final JsonMapper jsonMapper;

    public AiAnomalyEvaluator(ChatClient chatClient, JsonMapper jsonMapper) {
        this.chatClient = chatClient;
        this.jsonMapper = jsonMapper;
    }

    @CircuitBreaker(name = "fraudAiModel", fallbackMethod = "evaluateFallback")
    public AiAnomalyResult evaluate(
            FraudEvaluationRequest request,
            DeterministicRuleResult deterministic,
            long recentVelocity,
            boolean roundTripOrSelf
    ) {
        try {
            Map<String, Object> features = new LinkedHashMap<>();
            features.put("amount", request.amount());
            features.put("currency", request.currency());
            features.put("description", request.description() == null ? "" : request.description());
            features.put("sourceOwnerName", request.sourceOwnerName() == null ? "" : request.sourceOwnerName());
            features.put("destinationOwnerName", request.destinationOwnerName() == null ? "" : request.destinationOwnerName());
            features.put("deterministicScore", deterministic.score());
            features.put("triggeredRules", deterministic.triggeredRules());
            features.put("recentVelocity", recentVelocity);
            features.put("roundTripOrSelf", roundTripOrSelf);

            String userJson = jsonMapper.writeValueAsString(features);
            String raw = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(userJson)
                    .call()
                    .content();

            if (raw == null || raw.isBlank()) {
                return degradedFallback(deterministic, "Empty AI response");
            }
            JsonNode node = jsonMapper.readTree(raw);
            if (!node.hasNonNull("aiScore")) {
                return degradedFallback(deterministic, "AI response missing aiScore");
            }
            int score = Math.min(100, Math.max(0, node.get("aiScore").asInt()));
            String summary = node.hasNonNull("summary") ? node.get("summary").asText() : "AI anomaly evaluation completed.";
            String model = node.hasNonNull("model") ? node.get("model").asText() : "spring-ai-chat";
            return new AiAnomalyResult(score, summary, model, false);
        } catch (Exception ex) {
            log.warn("AI anomaly parse/call failed, degrading to deterministic score: {}", ex.getMessage());
            return degradedFallback(deterministic, ex.getMessage());
        }
    }

    public AiAnomalyResult evaluateFallback(
            FraudEvaluationRequest request,
            DeterministicRuleResult deterministic,
            long recentVelocity,
            boolean roundTripOrSelf,
            Throwable throwable
    ) {
        log.warn("fraudAiModel circuit breaker fallback active: {}", throwable.getMessage());
        return degradedFallback(deterministic, throwable.getMessage());
    }

    private AiAnomalyResult degradedFallback(DeterministicRuleResult deterministic, String reason) {
        return new AiAnomalyResult(
                deterministic.score(),
                "AI evaluator unavailable; using pure deterministic score (" + reason + ").",
                "deterministic-fallback",
                true
        );
    }
}
