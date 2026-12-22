package io.nexuspay.saga.service;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.saga.config.SagaProperties;
import io.nexuspay.saga.domain.CrossBorderSagaEntity;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
public class SagaEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SagaEventPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper jsonMapper;
    private final SagaProperties properties;

    public SagaEventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            JsonMapper jsonMapper,
            SagaProperties properties
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    public void publishSagaEvent(String eventType, CrossBorderSagaEntity saga) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("sagaId", saga.getId());
        payload.put("idempotencyKey", saga.getIdempotencyKey());
        payload.put("sourceAccountId", saga.getSourceAccountId());
        payload.put("destinationAccountId", saga.getDestinationAccountId());
        payload.put("amount", saga.getAmount());
        payload.put("sourceCurrency", saga.getSourceCurrency());
        payload.put("targetCurrency", saga.getTargetCurrency());
        payload.put("fxRate", saga.getFxRate());
        payload.put("convertedAmount", saga.getConvertedAmount());
        payload.put("fxQuoteId", saga.getFxQuoteId());
        payload.put("ledgerDebitRef", saga.getLedgerDebitRef());
        payload.put("ledgerRefundRef", saga.getLedgerRefundRef());
        payload.put("externalRailRef", saga.getExternalRailRef());
        payload.put("status", saga.getStatus().name());
        payload.put("failureReason", saga.getFailureReason());
        payload.put("occurredAt", Instant.now().toString());

        String topic = properties.getTopics().getSagaEvents();
        try {
            String json = jsonMapper.writeValueAsString(payload);
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, saga.getId().toString(), json);
            if (saga.getCorrelationId() != null && !saga.getCorrelationId().isBlank()) {
                record.headers().add(CorrelationHeaders.CORRELATION_ID, saga.getCorrelationId().getBytes(StandardCharsets.UTF_8));
            }
            if (saga.getTraceParent() != null && !saga.getTraceParent().isBlank()) {
                record.headers().add(CorrelationHeaders.TRACEPARENT, saga.getTraceParent().getBytes(StandardCharsets.UTF_8));
            }
            kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.error("Failed to publish {} for saga {} to {}: {}", eventType, saga.getId(), topic, ex.getMessage(), ex);
            throw new IllegalStateException("Failed to publish saga event " + eventType, ex);
        }
    }
}
