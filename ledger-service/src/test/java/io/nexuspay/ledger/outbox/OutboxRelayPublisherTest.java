package io.nexuspay.ledger.outbox;

import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRelayPublisherTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    @SuppressWarnings("unchecked")
    void publishesPendingEventsWithCorrelationHeadersAndMarksPublished() {
        OutboxRelayPublisher relay = new OutboxRelayPublisher(outboxEventRepository, kafkaTemplate, 50, 5);
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity event = OutboxEventEntity.pending(
                eventId,
                "TRANSFER",
                "tx-123",
                "TRANSFER_POSTED",
                Topics.LEDGER_EVENTS_V1,
                "{\"eventId\":\"" + eventId + "\"}",
                "corr-abc",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                Instant.now()
        );

        when(outboxEventRepository.findByStatusOrderByOccurredAtAsc(eq(OutboxEvent.OutboxStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        int published = relay.publishPendingEvents();

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxEvent.OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> record = recordCaptor.getValue();
        assertThat(record.topic()).isEqualTo(Topics.LEDGER_EVENTS_V1);
        assertThat(record.key()).isEqualTo("tx-123");
        assertThat(new String(record.headers().lastHeader("X-Correlation-Id").value(), StandardCharsets.UTF_8))
                .isEqualTo("corr-abc");
        assertThat(new String(record.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8))
                .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(new String(record.headers().lastHeader("X-Event-Type").value(), StandardCharsets.UTF_8))
                .isEqualTo("TRANSFER_POSTED");
        verify(outboxEventRepository).save(event);
    }

    @Test
    @SuppressWarnings("unchecked")
    void recordsFailureAndLeavesEventPendingWhenKafkaPublishFails() {
        OutboxRelayPublisher relay = new OutboxRelayPublisher(outboxEventRepository, kafkaTemplate, 50, 5);
        OutboxEventEntity event = OutboxEventEntity.pending(
                UUID.randomUUID(),
                "TRANSFER",
                "tx-fail",
                "TRANSFER_POSTED",
                Topics.LEDGER_EVENTS_V1,
                "{}",
                "corr-fail",
                null,
                Instant.now()
        );

        when(outboxEventRepository.findByStatusOrderByOccurredAtAsc(eq(OutboxEvent.OutboxStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(event));
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Broker unreachable"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failed);

        int published = relay.publishPendingEvents();

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxEvent.OutboxStatus.PENDING);
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getRetryCount()).isEqualTo(1);
        assertThat(event.getLastError()).contains("Broker unreachable");
        verify(outboxEventRepository).save(event);
    }
}
