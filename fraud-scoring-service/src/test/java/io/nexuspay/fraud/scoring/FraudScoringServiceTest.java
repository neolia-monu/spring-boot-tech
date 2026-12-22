package io.nexuspay.fraud.scoring;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.fraud.ai.AiAnomalyEvaluator;
import io.nexuspay.fraud.ai.AiAnomalyResult;
import io.nexuspay.fraud.api.dto.FraudEvaluationRequest;
import io.nexuspay.fraud.api.dto.FraudEvaluationResponse;
import io.nexuspay.fraud.domain.FraudAlertEntity;
import io.nexuspay.fraud.domain.ProcessedFraudEventEntity;
import io.nexuspay.fraud.repository.FraudAlertRepository;
import io.nexuspay.fraud.repository.ProcessedFraudEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudScoringServiceTest {

    @Mock
    private FraudAlertRepository fraudAlertRepository;

    @Mock
    private ProcessedFraudEventRepository processedFraudEventRepository;

    @Mock
    private AiAnomalyEvaluator aiAnomalyEvaluator;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private FraudScoringService service;
    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        FraudScoringProperties properties = new FraudScoringProperties();
        meterRegistry = new SimpleMeterRegistry();
        DeterministicFraudRuleEngine ruleEngine = new DeterministicFraudRuleEngine(properties);
        service = new FraudScoringService(
                fraudAlertRepository,
                processedFraudEventRepository,
                ruleEngine,
                aiAnomalyEvaluator,
                kafkaTemplate,
                JsonMapper.builder().build(),
                properties,
                meterRegistry
        );
        lenient().when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));
        lenient().when(fraudAlertRepository.save(any(FraudAlertEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void highRiskTransferPersistsAlertAndPublishesToKafkaWithCorrelationHeaders() {
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 15000.0000,
                  "currency": "USD",
                  "description": "urgent-wire settlement",
                  "sourceOwnerName": "Alice",
                  "destinationOwnerName": "Shell Holding",
                  "occurredAt": "2026-12-22T16:00:00Z"
                }
                """.formatted(eventId, transferId, src, dst);

        when(processedFraudEventRepository.existsById(eventId)).thenReturn(false);
        when(processedFraudEventRepository.countBySourceAccountIdAndProcessedAtAfter(any(), any())).thenReturn(0L);
        when(processedFraudEventRepository.existsBySourceAccountIdAndDestinationAccountIdAndProcessedAtAfter(any(), any(), any()))
                .thenReturn(false);
        when(aiAnomalyEvaluator.evaluate(any(), any(), anyLong(), anyBoolean()))
                .thenReturn(new AiAnomalyResult(88, "High amount + urgent keyword", "heuristic-fraud-v1", false));

        FraudEvaluationResponse response = service.processLedgerEvent(
                transferId.toString(), payload, "corr-fraud-1", "00-11111111111111112222222222222222-3333333333333333-01"
        );

        assertThat(response).isNotNull();
        assertThat(response.alertRaised()).isTrue();
        assertThat(response.finalScore()).isGreaterThanOrEqualTo(60);
        assertThat(response.riskLevel()).isIn("HIGH", "CRITICAL");

        verify(fraudAlertRepository).save(any(FraudAlertEntity.class));
        verify(processedFraudEventRepository).save(any(ProcessedFraudEventEntity.class));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> sent = captor.getValue();
        assertThat(sent.topic()).isEqualTo("fraud.alerts.v1");
        assertThat(new String(sent.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                .isEqualTo("corr-fraud-1");
        assertThat(new String(sent.headers().lastHeader(CorrelationHeaders.TRACEPARENT).value(), StandardCharsets.UTF_8))
                .isEqualTo("00-11111111111111112222222222222222-3333333333333333-01");
        assertThat(meterRegistry.get("nexuspay_fraud_alerts_total").counter().count()).isEqualTo(1.0);
    }

    @Test
    void duplicateLedgerEventIsSkippedIdempotently() {
        UUID eventId = UUID.randomUUID();
        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 20000.0000,
                  "currency": "USD",
                  "description": "sanctioned test",
                  "occurredAt": "2026-12-22T16:00:00Z"
                }
                """.formatted(eventId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        when(processedFraudEventRepository.existsById(eventId)).thenReturn(true);

        FraudEvaluationResponse response = service.processLedgerEvent("k1", payload, "corr-dup", null);

        assertThat(response).isNull();
        verify(fraudAlertRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));
    }

    @Test
    void dryRunEvaluationDoesNotPersistOrPublish() {
        when(processedFraudEventRepository.countBySourceAccountIdAndProcessedAtAfter(any(), any())).thenReturn(0L);
        when(processedFraudEventRepository.existsBySourceAccountIdAndDestinationAccountIdAndProcessedAtAfter(any(), any(), any()))
                .thenReturn(false);
        when(aiAnomalyEvaluator.evaluate(any(), any(), anyLong(), anyBoolean()))
                .thenReturn(new AiAnomalyResult(70, "Dry run anomaly", "deterministic-fallback", true));

        FraudEvaluationRequest req = new FraudEvaluationRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("12000.00"),
                "USD",
                "urgent-wire",
                "Alice",
                "Bob",
                Instant.now()
        );

        FraudEvaluationResponse res = service.evaluateDryRun(req);

        assertThat(res.dryRun()).isTrue();
        assertThat(res.aiDegraded()).isTrue();
        assertThat(res.finalScore()).isGreaterThanOrEqualTo(60);
        verify(fraudAlertRepository, never()).save(any());
        verify(processedFraudEventRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));
    }
}
