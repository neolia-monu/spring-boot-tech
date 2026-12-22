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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class AccountProjectionService {

    private static final Logger log = LoggerFactory.getLogger(AccountProjectionService.class);

    private final AccountProjectionRepository accountProjectionRepository;
    private final TransferHistoryProjectionRepository transferHistoryRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final AccountCacheService accountCacheService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper jsonMapper;
    private final String eventsTopic;
    private final String dlqTopic;

    public AccountProjectionService(
            AccountProjectionRepository accountProjectionRepository,
            TransferHistoryProjectionRepository transferHistoryRepository,
            ProcessedEventRepository processedEventRepository,
            AccountCacheService accountCacheService,
            KafkaTemplate<String, String> kafkaTemplate,
            JsonMapper jsonMapper,
            @Value("${nexuspay.account-query.topics.events:" + Topics.LEDGER_EVENTS_V1 + "}") String eventsTopic,
            @Value("${nexuspay.account-query.topics.dlq:" + Topics.LEDGER_EVENTS_V1_DLQ + "}") String dlqTopic
    ) {
        this.accountProjectionRepository = accountProjectionRepository;
        this.transferHistoryRepository = transferHistoryRepository;
        this.processedEventRepository = processedEventRepository;
        this.accountCacheService = accountCacheService;
        this.kafkaTemplate = kafkaTemplate;
        this.jsonMapper = jsonMapper;
        this.eventsTopic = eventsTopic;
        this.dlqTopic = dlqTopic;
    }

    @Transactional
    public boolean handleEvent(String key, String rawPayload, String correlationId, String traceParent) {
        JsonNode root;
        UUID eventId;
        String eventType;
        try {
            if (rawPayload == null || rawPayload.isBlank()) {
                throw new IllegalArgumentException("Empty event payload");
            }
            root = jsonMapper.readTree(rawPayload);
            eventId = requireUuid(root, "eventId");
            eventType = requireText(root, "eventType");
        } catch (Exception ex) {
            routeToDlq(key, rawPayload, correlationId, traceParent, "Invalid event envelope: " + ex.getMessage());
            return false;
        }

        if (processedEventRepository.existsById(eventId)) {
            log.debug("Skipping duplicate ledger event {}", eventId);
            return false;
        }

        try {
            switch (eventType) {
                case "ACCOUNT_CREATED" -> applyAccountCreated(eventId, root);
                case "TRANSFER_POSTED" -> applyTransferPosted(eventId, root, correlationId);
                default -> throw new IllegalArgumentException("Unsupported eventType: " + eventType);
            }
        } catch (Exception ex) {
            routeToDlq(key, rawPayload, correlationId, traceParent, "Projection failure: " + ex.getMessage());
            return false;
        }

        processedEventRepository.save(new ProcessedEventEntity(
                eventId,
                eventType,
                eventsTopic,
                correlationId,
                Instant.now()
        ));
        return true;
    }

    private void applyAccountCreated(UUID eventId, JsonNode root) {
        UUID accountId = requireUuid(root, "accountId");
        String accountNumber = requireText(root, "accountNumber");
        String ownerName = requireText(root, "ownerName");
        String currency = requireText(root, "currency");
        BigDecimal balance = requireDecimal(root, "balance");
        String status = root.hasNonNull("status") ? root.get("status").asText() : "ACTIVE";
        long version = root.hasNonNull("version") ? root.get("version").asLong() : 0L;
        Instant occurredAt = root.hasNonNull("occurredAt") ? Instant.parse(root.get("occurredAt").asText()) : Instant.now();

        AccountProjectionEntity entity = accountProjectionRepository.findById(accountId)
                .map(existing -> {
                    existing.applyIfNewer(balance, version, eventId, occurredAt);
                    return existing;
                })
                .orElseGet(() -> AccountProjectionEntity.create(
                        accountId, accountNumber, ownerName, currency, balance, status, version, eventId, occurredAt
                ));

        AccountProjectionEntity saved = accountProjectionRepository.save(entity);
        accountCacheService.warmBalance(saved);
        accountCacheService.evictStatement(accountId);
    }

    private void applyTransferPosted(UUID eventId, JsonNode root, String correlationId) {
        UUID transferId = requireUuid(root, "transferId");
        UUID sourceId = requireUuid(root, "sourceAccountId");
        UUID destId = requireUuid(root, "destinationAccountId");
        String sourceNumber = requireText(root, "sourceAccountNumber");
        String destNumber = requireText(root, "destinationAccountNumber");
        String sourceOwner = root.hasNonNull("sourceOwnerName") ? root.get("sourceOwnerName").asText() : sourceNumber;
        String destOwner = root.hasNonNull("destinationOwnerName") ? root.get("destinationOwnerName").asText() : destNumber;
        BigDecimal sourceBalanceAfter = requireDecimal(root, "sourceBalanceAfter");
        BigDecimal destBalanceAfter = requireDecimal(root, "destinationBalanceAfter");
        long sourceVersion = root.hasNonNull("sourceVersion") ? root.get("sourceVersion").asLong() : 0L;
        long destVersion = root.hasNonNull("destinationVersion") ? root.get("destinationVersion").asLong() : 0L;
        BigDecimal amount = requireDecimal(root, "amount");
        String currency = requireText(root, "currency");
        String description = root.hasNonNull("description") ? root.get("description").asText() : null;
        Instant occurredAt = root.hasNonNull("occurredAt") ? Instant.parse(root.get("occurredAt").asText()) : Instant.now();

        AccountProjectionEntity source = accountProjectionRepository.findById(sourceId)
                .map(existing -> {
                    existing.applyIfNewer(sourceBalanceAfter, sourceVersion, eventId, occurredAt);
                    return existing;
                })
                .orElseGet(() -> AccountProjectionEntity.create(
                        sourceId, sourceNumber, sourceOwner, currency, sourceBalanceAfter, "ACTIVE", sourceVersion, eventId, occurredAt
                ));

        AccountProjectionEntity dest = accountProjectionRepository.findById(destId)
                .map(existing -> {
                    existing.applyIfNewer(destBalanceAfter, destVersion, eventId, occurredAt);
                    return existing;
                })
                .orElseGet(() -> AccountProjectionEntity.create(
                        destId, destNumber, destOwner, currency, destBalanceAfter, "ACTIVE", destVersion, eventId, occurredAt
                ));

        AccountProjectionEntity savedSource = accountProjectionRepository.save(source);
        AccountProjectionEntity savedDest = accountProjectionRepository.save(dest);

        TransferHistoryProjectionEntity debitRow = TransferHistoryProjectionEntity.of(
                UUID.randomUUID(), transferId, sourceId, destId, "DEBIT",
                amount, currency, sourceBalanceAfter, description, correlationId, occurredAt
        );
        TransferHistoryProjectionEntity creditRow = TransferHistoryProjectionEntity.of(
                UUID.randomUUID(), transferId, destId, sourceId, "CREDIT",
                amount, currency, destBalanceAfter, description, correlationId, occurredAt
        );
        transferHistoryRepository.saveAll(List.of(debitRow, creditRow));

        accountCacheService.warmBalance(savedSource);
        accountCacheService.warmBalance(savedDest);
        accountCacheService.evictStatement(sourceId);
        accountCacheService.evictStatement(destId);
    }

    private void routeToDlq(String key, String rawPayload, String correlationId, String traceParent, String reason) {
        log.warn("Routing poisoned event (key={}) to DLQ {}: {}", key, dlqTopic, reason);
        ProducerRecord<String, String> dlqRecord = new ProducerRecord<>(dlqTopic, key, rawPayload == null ? "" : rawPayload);
        dlqRecord.headers().add("X-Original-Topic", eventsTopic.getBytes(StandardCharsets.UTF_8));
        dlqRecord.headers().add("X-DLQ-Reason", reason.getBytes(StandardCharsets.UTF_8));
        if (correlationId != null && !correlationId.isBlank()) {
            dlqRecord.headers().add(CorrelationHeaders.CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
        }
        if (traceParent != null && !traceParent.isBlank()) {
            dlqRecord.headers().add(CorrelationHeaders.TRACEPARENT, traceParent.getBytes(StandardCharsets.UTF_8));
        }
        try {
            kafkaTemplate.send(dlqRecord).get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.error("Failed to publish message to DLQ {}: {}", dlqTopic, ex.getMessage(), ex);
        }
    }

    private UUID requireUuid(JsonNode node, String field) {
        return UUID.fromString(requireText(node, field));
    }

    private String requireText(JsonNode node, String field) {
        if (!node.hasNonNull(field) || node.get(field).asText().isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + field);
        }
        return node.get(field).asText();
    }

    private BigDecimal requireDecimal(JsonNode node, String field) {
        if (!node.hasNonNull(field)) {
            throw new IllegalArgumentException("Missing required decimal field: " + field);
        }
        return new BigDecimal(node.get(field).asText());
    }
}
