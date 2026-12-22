package io.nexuspay.ledger.outbox;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(prefix = "nexuspay.ledger.outbox", name = "mode", havingValue = "polling", matchIfMissing = true)
public class OutboxRelayPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayPublisher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int batchSize;
    private final int maxRetries;

    public OutboxRelayPublisher(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${nexuspay.ledger.outbox.batch-size:50}") int batchSize,
            @Value("${nexuspay.ledger.outbox.max-retries:5}") int maxRetries
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
    }

    @Scheduled(fixedDelayString = "${nexuspay.ledger.outbox.poll-interval-ms:1000}")
    @CircuitBreaker(name = "outboxRelay", fallbackMethod = "relayFallback")
    @Transactional
    public int publishPendingEvents() {
        List<OutboxEventEntity> pending = outboxEventRepository.findByStatusOrderByOccurredAtAsc(
                OutboxEvent.OutboxStatus.PENDING,
                PageRequest.of(0, batchSize)
        );
        if (pending.isEmpty()) {
            return 0;
        }

        int publishedCount = 0;
        for (OutboxEventEntity event : pending) {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    event.getTopic(),
                    event.getAggregateId(),
                    event.getPayload()
            );
            record.headers().add("X-Event-Id", event.getEventId().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("X-Event-Type", event.getEventType().getBytes(StandardCharsets.UTF_8));
            if (event.getCorrelationId() != null && !event.getCorrelationId().isBlank()) {
                record.headers().add(
                        CorrelationHeaders.CORRELATION_ID,
                        event.getCorrelationId().getBytes(StandardCharsets.UTF_8)
                );
            }
            if (event.getTraceParent() != null && !event.getTraceParent().isBlank()) {
                record.headers().add(
                        CorrelationHeaders.TRACEPARENT,
                        event.getTraceParent().getBytes(StandardCharsets.UTF_8)
                );
            }

            try {
                kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
                event.markPublished(Instant.now());
                outboxEventRepository.save(event);
                publishedCount++;
            } catch (Exception ex) {
                log.warn("Failed to publish outbox event {} to topic {}: {}",
                        event.getEventId(), event.getTopic(), ex.getMessage());
                event.recordFailure(ex.getMessage(), maxRetries);
                outboxEventRepository.save(event);
            }
        }
        return publishedCount;
    }

    @SuppressWarnings("unused")
    private int relayFallback(Throwable throwable) {
        log.warn("Outbox relay circuit breaker active: {}", throwable.getMessage());
        return 0;
    }
}
