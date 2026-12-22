package io.nexuspay.query.consumer;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.Topics;
import io.nexuspay.query.cache.AccountCacheService;
import io.nexuspay.query.domain.AccountProjectionEntity;
import io.nexuspay.query.domain.ProcessedEventEntity;
import io.nexuspay.query.domain.TransferHistoryProjectionEntity;
import io.nexuspay.query.repository.AccountProjectionRepository;
import io.nexuspay.query.repository.ProcessedEventRepository;
import io.nexuspay.query.repository.TransferHistoryProjectionRepository;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountProjectionServiceTest {

    @Mock
    private AccountProjectionRepository accountProjectionRepository;
    @Mock
    private TransferHistoryProjectionRepository transferHistoryRepository;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private AccountCacheService accountCacheService;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private AccountProjectionService projectionService;

    @BeforeEach
    void setUp() {
        projectionService = new AccountProjectionService(
                accountProjectionRepository,
                transferHistoryRepository,
                processedEventRepository,
                accountCacheService,
                kafkaTemplate,
                JsonMapper.builder().build(),
                Topics.LEDGER_EVENTS_V1,
                Topics.LEDGER_EVENTS_V1_DLQ
        );
    }

    @Test
    void processesTransferPostedEventUpdatesProjectionsAndRefreshesCache() {
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID destId = UUID.randomUUID();

        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "sourceAccountNumber": "ACC-SRC",
                  "destinationAccountNumber": "ACC-DST",
                  "sourceOwnerName": "Alice",
                  "destinationOwnerName": "Bob",
                  "sourceBalanceAfter": 800.0000,
                  "destinationBalanceAfter": 450.0000,
                  "sourceVersion": 1,
                  "destinationVersion": 1,
                  "amount": 200.0000,
                  "currency": "USD",
                  "description": "Payment",
                  "occurredAt": "2026-12-22T15:00:00Z"
                }
                """.formatted(eventId, transferId, sourceId, destId);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);
        when(accountProjectionRepository.findById(sourceId)).thenReturn(Optional.empty());
        when(accountProjectionRepository.findById(destId)).thenReturn(Optional.empty());
        when(accountProjectionRepository.save(any(AccountProjectionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        boolean processed = projectionService.handleEvent(transferId.toString(), payload, "corr-1", "00-trace-1");

        assertThat(processed).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TransferHistoryProjectionEntity>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(transferHistoryRepository).saveAll(historyCaptor.capture());
        assertThat(historyCaptor.getValue()).hasSize(2);
        verify(processedEventRepository).save(any(ProcessedEventEntity.class));
        verify(accountCacheService, org.mockito.Mockito.times(2)).warmBalance(any(AccountProjectionEntity.class));
        verify(accountCacheService).evictStatement(sourceId);
        verify(accountCacheService).evictStatement(destId);
    }

    @Test
    void skipsDuplicateEventIdWithoutMutatingProjectionsOrCache() {
        UUID eventId = UUID.randomUUID();
        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "ACCOUNT_CREATED",
                  "accountId": "%s",
                  "accountNumber": "ACC-DUP",
                  "ownerName": "Alice",
                  "currency": "USD",
                  "balance": 100.0000,
                  "version": 0,
                  "occurredAt": "2026-12-22T15:00:00Z"
                }
                """.formatted(eventId, UUID.randomUUID());

        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        boolean processed = projectionService.handleEvent("key-1", payload, "corr-dup", null);

        assertThat(processed).isFalse();
        verify(accountProjectionRepository, never()).save(any());
        verify(transferHistoryRepository, never()).saveAll(any());
        verify(accountCacheService, never()).warmBalance(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void routesMalformedPayloadToDlqWithDiagnosticHeaders() {
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        boolean processed = projectionService.handleEvent("bad-key", "{not-json", "corr-bad", "00-trace-bad");

        assertThat(processed).isFalse();
        ArgumentCaptor<ProducerRecord<String, String>> dlqCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(dlqCaptor.capture());
        ProducerRecord<String, String> dlqRecord = dlqCaptor.getValue();
        assertThat(dlqRecord.topic()).isEqualTo(Topics.LEDGER_EVENTS_V1_DLQ);
        assertThat(dlqRecord.key()).isEqualTo("bad-key");
        assertThat(dlqRecord.value()).isEqualTo("{not-json");
        assertThat(new String(dlqRecord.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                .isEqualTo("corr-bad");
        assertThat(new String(dlqRecord.headers().lastHeader(CorrelationHeaders.TRACEPARENT).value(), StandardCharsets.UTF_8))
                .isEqualTo("00-trace-bad");
        assertThat(dlqRecord.headers().lastHeader("X-DLQ-Reason")).isNotNull();
    }
}
