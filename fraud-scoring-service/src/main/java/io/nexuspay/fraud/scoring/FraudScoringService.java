package io.nexuspay.fraud.scoring;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.fraud.ai.AiAnomalyEvaluator;
import io.nexuspay.fraud.ai.AiAnomalyResult;
import io.nexuspay.fraud.api.dto.FraudAlertResponse;
import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import io.nexuspay.fraud.api.dto.FraudEvaluationResponse;
import io.nexuspay.fraud.domain.FraudAlertEntity;
import io.nexuspay.fraud.domain.ProcessedFraudEventEntity;
import io.nexuspay.fraud.repository.FraudAlertRepository;
import io.nexuspay.fraud.repository.ProcessedFraudEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class FraudScoringService {

    private static final Logger log = LoggerFactory.getLogger(FraudScoringService.class);

    private final FraudAlertRepository fraudAlertRepository;
    private final ProcessedFraudEventRepository processedFraudEventRepository;
    private final DeterministicFraudRuleEngine ruleEngine;
    private final AiAnomalyEvaluator aiAnomalyEvaluator;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper jsonMapper;
    private final FraudScoringProperties properties;
    private final MeterRegistry meterRegistry;

    public FraudScoringService(
            FraudAlertRepository fraudAlertRepository,
            ProcessedFraudEventRepository processedFraudEventRepository,
            DeterministicFraudRuleEngine ruleEngine,
            AiAnomalyEvaluator aiAnomalyEvaluator,
            KafkaTemplate<String, String> kafkaTemplate,
            JsonMapper jsonMapper,
            FraudScoringProperties properties,
            MeterRegistry meterRegistry
    ) {
        this.fraudAlertRepository = fraudAlertRepository;
        this.processedFraudEventRepository = processedFraudEventRepository;
        this.ruleEngine = ruleEngine;
        this.aiAnomalyEvaluator = aiAnomalyEvaluator;
        this.kafkaTemplate = kafkaTemplate;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public FraudEvaluationResponse processLedgerEvent(
            String key,
            String rawPayload,
            String correlationId,
            String traceParent
    ) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return null;
        }
        JsonNode root;
        UUID eventId;
        String eventType;
        try {
            root = jsonMapper.readTree(rawPayload);
            eventId = UUID.fromString(root.get("eventId").asText());
            eventType = root.get("eventType").asText();
        } catch (Exception ex) {
            log.warn("Ignoring malformed ledger event (key={}): {}", key, ex.getMessage());
            return null;
        }

        if (processedFraudEventRepository.existsById(eventId)) {
            log.debug("Skipping duplicate fraud evaluation for eventId={}", eventId);
            return null;
        }

        if (!"TRANSFER_POSTED".equals(eventType)) {
            processedFraudEventRepository.save(new ProcessedFraudEventEntity(
                    eventId,
                    eventType,
                    properties.getTopics().getLedgerEvents(),
                    null,
                    null,
                    null,
                    correlationId,
                    Instant.now()
            ));
            return null;
        }

        FraudEvaluationRequest request = toRequest(eventId, root);
        ScoringOutcome outcome = score(request);

        UUID alertId = null;
        boolean alertRaised = outcome.finalScore() >= properties.getAlertThreshold();
        if (alertRaised) {
            alertId = UUID.randomUUID();
            FraudAlertEntity entity = new FraudAlertEntity(
                    alertId,
                    request.eventId(),
                    request.transferId(),
                    request.sourceAccountId(),
                    request.destinationAccountId(),
                    request.amount(),
                    request.currency(),
                    truncate(request.description(), 500),
                    outcome.deterministic().score(),
                    outcome.ai().degraded() ? null : outcome.ai().aiScore(),
                    outcome.finalScore(),
                    outcome.riskLevel(),
                    String.join(",", outcome.deterministic().triggeredRules()),
                    truncate(outcome.ai().summary(), 1000),
                    outcome.ai().model(),
                    outcome.ai().degraded(),
                    correlationId,
                    traceParent,
                    request.occurredAt(),
                    Instant.now()
            );
            fraudAlertRepository.save(entity);
            publishAlert(entity, outcome.deterministic().triggeredRules());
            meterRegistry.counter(
                    "nexuspay_fraud_alerts_total",
                    "risk_level", outcome.riskLevel(),
                    "ai_degraded", Boolean.toString(outcome.ai().degraded())
            ).increment();
        }

        recordScoreMetric(outcome.finalScore(), outcome.ai().degraded());

        processedFraudEventRepository.save(new ProcessedFraudEventEntity(
                eventId,
                eventType,
                properties.getTopics().getLedgerEvents(),
                request.sourceAccountId(),
                request.destinationAccountId(),
                outcome.finalScore(),
                correlationId,
                Instant.now()
        ));

        return new FraudEvaluationResponse(
                alertRaised,
                alertId,
                request.eventId(),
                request.transferId(),
                outcome.deterministic().score(),
                outcome.ai().degraded() ? null : outcome.ai().aiScore(),
                outcome.finalScore(),
                outcome.riskLevel(),
                outcome.deterministic().triggeredRules(),
                outcome.ai().summary(),
                outcome.ai().model(),
                outcome.ai().degraded(),
                false
        );
    }

    @Transactional(readOnly = true)
    public FraudEvaluationResponse evaluateDryRun(FraudEvaluationRequest request) {
        ScoringOutcome outcome = score(request);
        recordScoreMetric(outcome.finalScore(), outcome.ai().degraded());
        boolean alertRaised = outcome.finalScore() >= properties.getAlertThreshold();
        return new FraudEvaluationResponse(
                alertRaised,
                null,
                request.eventId(),
                request.transferId(),
                outcome.deterministic().score(),
                outcome.ai().degraded() ? null : outcome.ai().aiScore(),
                outcome.finalScore(),
                outcome.riskLevel(),
                outcome.deterministic().triggeredRules(),
                outcome.ai().summary(),
                outcome.ai().model(),
                outcome.ai().degraded(),
                true
        );
    }

    @Transactional(readOnly = true)
    public List<FraudAlertResponse> listAlerts(Integer minScore) {
        List<FraudAlertEntity> entities = minScore == null
                ? fraudAlertRepository.findAllByOrderByCreatedAtDesc()
                : fraudAlertRepository.findByFinalScoreGreaterThanEqualOrderByCreatedAtDesc(minScore);
        return entities.stream().map(FraudAlertResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public FraudAlertResponse getAlert(UUID id) {
        FraudAlertEntity entity = fraudAlertRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Fraud alert not found: " + id));
        return FraudAlertResponse.from(entity);
    }

    private ScoringOutcome score(FraudEvaluationRequest request) {
        Instant windowStart = Instant.now().minus(Duration.ofMinutes(properties.getVelocityWindowMinutes()));
        long recentSourceCount = processedFraudEventRepository
                .countBySourceAccountIdAndProcessedAtAfter(request.sourceAccountId(), windowStart);
        boolean reverseTransferSeen = processedFraudEventRepository
                .existsBySourceAccountIdAndDestinationAccountIdAndProcessedAtAfter(
                        request.destinationAccountId(), request.sourceAccountId(), windowStart
                );

        DeterministicRuleResult deterministic = ruleEngine.evaluate(request, recentSourceCount, reverseTransferSeen);
        boolean roundTripOrSelf = reverseTransferSeen || request.sourceAccountId().equals(request.destinationAccountId());
        AiAnomalyResult ai = aiAnomalyEvaluator.evaluate(request, deterministic, recentSourceCount, roundTripOrSelf);

        int finalScore = ai.degraded()
                ? deterministic.score()
                : Math.min(100, Math.max(deterministic.score(), (int) Math.round(deterministic.score() * 0.6 + ai.aiScore() * 0.4)));
        return new ScoringOutcome(deterministic, ai, finalScore, classifyRisk(finalScore));
    }

    private String classifyRisk(int score) {
        if (score >= 85) {
            return "CRITICAL";
        }
        if (score >= properties.getAlertThreshold()) {
            return "HIGH";
        }
        if (score >= 30) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private void publishAlert(FraudAlertEntity entity, List<String> rules) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("alertId", entity.getId());
        payload.put("eventType", "FRAUD_ALERT_RAISED");
        payload.put("eventId", entity.getEventId());
        payload.put("transferId", entity.getTransferId());
        payload.put("sourceAccountId", entity.getSourceAccountId());
        payload.put("destinationAccountId", entity.getDestinationAccountId());
        payload.put("amount", entity.getAmount());
        payload.put("currency", entity.getCurrency());
        payload.put("deterministicScore", entity.getDeterministicScore());
        payload.put("aiScore", entity.getAiScore());
        payload.put("finalScore", entity.getFinalScore());
        payload.put("riskLevel", entity.getRiskLevel());
        payload.put("triggeredRules", rules);
        payload.put("modelUsed", entity.getModelUsed());
        payload.put("aiDegraded", entity.isAiDegraded());
        payload.put("occurredAt", entity.getOccurredAt().toString());

        String topic = properties.getTopics().getFraudAlerts();
        String key = entity.getTransferId() != null ? entity.getTransferId().toString() : entity.getId().toString();
        try {
            String json = jsonMapper.writeValueAsString(payload);
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, json);
            if (entity.getCorrelationId() != null && !entity.getCorrelationId().isBlank()) {
                record.headers().add(CorrelationHeaders.CORRELATION_ID, entity.getCorrelationId().getBytes(StandardCharsets.UTF_8));
            }
            if (entity.getTraceParent() != null && !entity.getTraceParent().isBlank()) {
                record.headers().add(CorrelationHeaders.TRACEPARENT, entity.getTraceParent().getBytes(StandardCharsets.UTF_8));
            }
            kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.error("Failed to publish fraud alert {} to topic {}: {}", entity.getId(), topic, ex.getMessage(), ex);
            throw new IllegalStateException("Failed to publish fraud alert event", ex);
        }
    }

    private void recordScoreMetric(int finalScore, boolean aiDegraded) {
        DistributionSummary.builder("nexuspay_fraud_score")
                .tag("mode", aiDegraded ? "fallback" : "hybrid")
                .register(meterRegistry)
                .record(finalScore);
    }

    private FraudEvaluationRequest toRequest(UUID eventId, JsonNode root) {
        UUID transferId = root.hasNonNull("transferId") ? UUID.fromString(root.get("transferId").asText()) : null;
        UUID sourceAccountId = UUID.fromString(root.get("sourceAccountId").asText());
        UUID destAccountId = UUID.fromString(root.get("destinationAccountId").asText());
        BigDecimal amount = new BigDecimal(root.get("amount").asText());
        String currency = root.get("currency").asText();
        String description = root.hasNonNull("description") ? root.get("description").asText() : null;
        String sourceOwner = root.hasNonNull("sourceOwnerName") ? root.get("sourceOwnerName").asText() : null;
        String destOwner = root.hasNonNull("destinationOwnerName") ? root.get("destinationOwnerName").asText() : null;
        Instant occurredAt = root.hasNonNull("occurredAt") ? Instant.parse(root.get("occurredAt").asText()) : Instant.now();
        return new FraudEvaluationRequest(eventId, transferId, sourceAccountId, destAccountId, amount, currency, description, sourceOwner, destOwner, occurredAt);
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    private record ScoringOutcome(
            DeterministicRuleResult deterministic,
            AiAnomalyResult ai,
            int finalScore,
            String riskLevel
    ) {
    }
}
