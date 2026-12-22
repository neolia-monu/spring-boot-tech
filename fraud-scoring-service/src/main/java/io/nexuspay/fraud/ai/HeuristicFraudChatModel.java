package io.nexuspay.fraud.ai;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Offline default Spring AI {@link ChatModel} implementation scoring structured payment features
 * deterministically so the service runs cleanly with zero external API keys.
 * Activate {@code openai} profile with {@code spring-ai-starter-model-openai} to swap in a live LLM.
 */
public class HeuristicFraudChatModel implements ChatModel {

    private static final String MODEL_NAME = "heuristic-fraud-v1";
    private static final Pattern HIGH_RISK_TERMS = Pattern.compile("(?i)(sanctioned|urgent-wire|shell|offshore|crypto-mixer)");

    private final JsonMapper jsonMapper;

    public HeuristicFraudChatModel(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        String userContent = prompt.getUserMessage() != null ? prompt.getUserMessage().getText() : prompt.getContents();
        int score = 5;
        List<String> signals = new ArrayList<>();

        try {
            JsonNode features = jsonMapper.readTree(userContent);
            BigDecimal amount = features.hasNonNull("amount")
                    ? new BigDecimal(features.get("amount").asText())
                    : BigDecimal.ZERO;
            String description = features.hasNonNull("description") ? features.get("description").asText() : "";
            String sourceOwner = features.hasNonNull("sourceOwnerName") ? features.get("sourceOwnerName").asText() : "";
            String destOwner = features.hasNonNull("destinationOwnerName") ? features.get("destinationOwnerName").asText() : "";
            int detScore = features.hasNonNull("deterministicScore") ? features.get("deterministicScore").asInt() : 0;
            long recentVelocity = features.hasNonNull("recentVelocity") ? features.get("recentVelocity").asLong() : 0L;
            boolean roundTrip = features.hasNonNull("roundTripOrSelf") && features.get("roundTripOrSelf").asBoolean();

            if (amount.compareTo(new BigDecimal("10000")) >= 0) {
                score += 28;
                signals.add("elevated transfer size");
            } else if (amount.compareTo(new BigDecimal("5000")) >= 0) {
                score += 12;
                signals.add("moderate-high amount");
            }

            if (amount.compareTo(new BigDecimal("1000")) >= 0
                    && amount.remainder(new BigDecimal("1000")).compareTo(BigDecimal.ZERO) == 0) {
                score += 7;
                signals.add("round-amount structuring indicator");
            }

            String text = (description + " " + sourceOwner + " " + destOwner).toLowerCase(Locale.ROOT);
            if (HIGH_RISK_TERMS.matcher(text).find()) {
                score += 42;
                signals.add("high-risk counterparty or memo language");
            }

            if (recentVelocity >= 3) {
                score += 20;
                signals.add("burst velocity from source account");
            }

            if (roundTrip) {
                score += 22;
                signals.add("self or round-trip flow pattern");
            }

            // Softly anchor toward deterministic risk severity without exceeding 100
            score = Math.max(score, (int) Math.round(detScore * 0.85));
        } catch (Exception ex) {
            score = 10;
            signals.add("fallback feature parse");
        }

        int bounded = Math.min(100, Math.max(0, score));
        String summary = signals.isEmpty()
                ? "Routine low-risk transfer profile."
                : "AI anomaly signals: " + String.join(", ", signals) + ".";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("aiScore", bounded);
        payload.put("summary", summary);
        payload.put("model", MODEL_NAME);

        try {
            String json = jsonMapper.writeValueAsString(payload);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize heuristic AI response", ex);
        }
    }
}
