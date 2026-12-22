package io.nexuspay.ledger.service;

import io.nexuspay.common.error.IdempotencyConflictException;
import io.nexuspay.common.error.InsufficientFundsException;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.api.dto.AccountResponse;
import io.nexuspay.ledger.api.dto.CreateAccountRequest;
import io.nexuspay.ledger.api.dto.TransferRequest;
import io.nexuspay.ledger.api.dto.TransferResponse;
import io.nexuspay.ledger.api.dto.TransferResult;
import io.nexuspay.ledger.domain.AccountEntity;
import io.nexuspay.ledger.domain.EntryType;
import io.nexuspay.ledger.domain.IdempotencyKeyEntity;
import io.nexuspay.ledger.domain.LedgerEntryEntity;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.domain.TransferEntity;
import io.nexuspay.ledger.repository.AccountRepository;
import io.nexuspay.ledger.repository.IdempotencyKeyRepository;
import io.nexuspay.ledger.repository.LedgerEntryRepository;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import io.nexuspay.ledger.repository.TransferRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class LedgerService {

    private final AccountRepository accountRepository;
    private final TransferRepository transferRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;
    private final String outboxTopic;
    private final long idempotencyTtlHours;

    public LedgerService(
            AccountRepository accountRepository,
            TransferRepository transferRepository,
            LedgerEntryRepository ledgerEntryRepository,
            IdempotencyKeyRepository idempotencyKeyRepository,
            OutboxEventRepository outboxEventRepository,
            JsonMapper jsonMapper,
            @Value("${nexuspay.ledger.outbox.topic:" + Topics.LEDGER_EVENTS_V1 + "}") String outboxTopic,
            @Value("${nexuspay.ledger.idempotency-ttl-hours:24}") long idempotencyTtlHours
    ) {
        this.accountRepository = accountRepository;
        this.transferRepository = transferRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.jsonMapper = jsonMapper;
        this.outboxTopic = outboxTopic;
        this.idempotencyTtlHours = idempotencyTtlHours;
    }

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, String correlationId, String traceParent) {
        if (accountRepository.existsByAccountNumber(request.accountNumber())) {
            throw new IllegalArgumentException("Account number already exists: " + request.accountNumber());
        }

        UUID accountId = UUID.randomUUID();
        AccountEntity saved = accountRepository.save(AccountEntity.create(
                accountId,
                request.accountNumber().trim(),
                request.ownerName().trim(),
                request.currency().trim().toUpperCase(),
                request.initialBalance()
        ));

        UUID eventId = UUID.randomUUID();
        Instant now = saved.getCreatedAt();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId.toString());
        payload.put("eventType", "ACCOUNT_CREATED");
        payload.put("accountId", saved.getId().toString());
        payload.put("accountNumber", saved.getAccountNumber());
        payload.put("ownerName", saved.getOwnerName());
        payload.put("currency", saved.getCurrency());
        payload.put("balance", saved.getBalance());
        payload.put("status", saved.getStatus());
        payload.put("version", saved.getVersion());
        payload.put("correlationId", correlationId);
        payload.put("traceParent", traceParent);
        payload.put("occurredAt", now.toString());

        outboxEventRepository.save(OutboxEventEntity.pending(
                eventId,
                "ACCOUNT",
                saved.getId().toString(),
                "ACCOUNT_CREATED",
                outboxTopic,
                jsonMapper.writeValueAsString(payload),
                correlationId,
                traceParent,
                now
        ));

        return toAccountResponse(saved);
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID accountId) {
        AccountEntity account = accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
        return toAccountResponse(account);
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(UUID transferId) {
        TransferEntity transfer = transferRepository.findById(transferId)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found: " + transferId));
        List<LedgerEntryEntity> entries = ledgerEntryRepository.findByTransferId(transferId);
        return toTransferResponse(transfer, entries);
    }

    @Transactional
    public TransferResult executeTransfer(
            TransferRequest request,
            String idempotencyKey,
            String correlationId,
            String traceParent
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("X-Idempotency-Key header is required");
        }
        String normalizedKey = idempotencyKey.trim();
        String requestHash = RequestHasher.sha256Transfer(request);
        Instant now = Instant.now();

        Optional<IdempotencyKeyEntity> existingKey = idempotencyKeyRepository.findById(normalizedKey);
        if (existingKey.isPresent() && !existingKey.get().isExpiredAt(now)) {
            IdempotencyKeyEntity record = existingKey.get();
            if (!record.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                        "X-Idempotency-Key '" + normalizedKey + "' was already used with a different transfer payload"
                );
            }
            return new TransferResult(record.getResponseStatus(), record.getResponseBody(), true);
        }

        if (request.sourceAccountId().equals(request.destinationAccountId())) {
            throw new IllegalArgumentException("Source and destination accounts must be different");
        }

        // Load in deterministic UUID order to prevent deadlocks under concurrent transfers.
        UUID firstId = request.sourceAccountId().compareTo(request.destinationAccountId()) < 0
                ? request.sourceAccountId()
                : request.destinationAccountId();
        UUID secondId = firstId.equals(request.sourceAccountId())
                ? request.destinationAccountId()
                : request.sourceAccountId();

        AccountEntity first = accountRepository.findById(firstId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + firstId));
        AccountEntity second = accountRepository.findById(secondId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + secondId));

        AccountEntity source = firstId.equals(request.sourceAccountId()) ? first : second;
        AccountEntity destination = firstId.equals(request.sourceAccountId()) ? second : first;

        String transferCurrency = request.currency().trim().toUpperCase();
        if (!source.getCurrency().equalsIgnoreCase(transferCurrency)
                || !destination.getCurrency().equalsIgnoreCase(transferCurrency)) {
            throw new IllegalArgumentException("Account currency mismatch for transfer currency " + transferCurrency);
        }

        BigDecimal amount = request.amount().setScale(4, RoundingMode.HALF_UP);
        if (source.getBalance().compareTo(amount) < 0) {
            throw new InsufficientFundsException(
                    "Insufficient funds in account " + source.getId() + ": available " + source.getBalance()
            );
        }

        source.debit(amount);
        destination.credit(amount);

        AccountEntity savedSource = accountRepository.save(source);
        AccountEntity savedDestination = accountRepository.save(destination);

        UUID transferId = UUID.randomUUID();
        TransferEntity transfer = transferRepository.save(TransferEntity.posted(
                transferId,
                savedSource.getId(),
                savedDestination.getId(),
                amount,
                transferCurrency,
                request.description(),
                normalizedKey,
                correlationId,
                now
        ));

        LedgerEntryEntity debitEntry = LedgerEntryEntity.of(
                UUID.randomUUID(),
                transferId,
                savedSource.getId(),
                EntryType.DEBIT,
                amount,
                transferCurrency,
                savedSource.getBalance(),
                now
        );
        LedgerEntryEntity creditEntry = LedgerEntryEntity.of(
                UUID.randomUUID(),
                transferId,
                savedDestination.getId(),
                EntryType.CREDIT,
                amount,
                transferCurrency,
                savedDestination.getBalance(),
                now
        );
        List<LedgerEntryEntity> savedEntries = ledgerEntryRepository.saveAll(List.of(debitEntry, creditEntry));

        // Transactional Outbox event persisted atomically in the same DB transaction.
        // Note: Hibernate increments @Version on flush; expose optimistic next version safely or flush first.
        accountRepository.flush();
        UUID eventId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId.toString());
        payload.put("eventType", "TRANSFER_POSTED");
        payload.put("transferId", transferId.toString());
        payload.put("sourceAccountId", savedSource.getId().toString());
        payload.put("destinationAccountId", savedDestination.getId().toString());
        payload.put("sourceAccountNumber", savedSource.getAccountNumber());
        payload.put("destinationAccountNumber", savedDestination.getAccountNumber());
        payload.put("sourceOwnerName", savedSource.getOwnerName());
        payload.put("destinationOwnerName", savedDestination.getOwnerName());
        payload.put("sourceBalanceAfter", savedSource.getBalance());
        payload.put("destinationBalanceAfter", savedDestination.getBalance());
        payload.put("sourceVersion", savedSource.getVersion());
        payload.put("destinationVersion", savedDestination.getVersion());
        payload.put("amount", amount);
        payload.put("currency", transferCurrency);
        payload.put("description", request.description());
        payload.put("correlationId", correlationId);
        payload.put("traceParent", traceParent);
        payload.put("occurredAt", now.toString());

        outboxEventRepository.save(OutboxEventEntity.pending(
                eventId,
                "TRANSFER",
                transferId.toString(),
                "TRANSFER_POSTED",
                outboxTopic,
                jsonMapper.writeValueAsString(payload),
                correlationId,
                traceParent,
                now
        ));

        TransferResponse response = toTransferResponse(transfer, savedEntries);
        String responseJson = jsonMapper.writeValueAsString(response);

        idempotencyKeyRepository.save(new IdempotencyKeyEntity(
                normalizedKey,
                requestHash,
                201,
                responseJson,
                now,
                now.plus(idempotencyTtlHours, ChronoUnit.HOURS)
        ));

        return new TransferResult(201, responseJson, false);
    }

    private AccountResponse toAccountResponse(AccountEntity entity) {
        return new AccountResponse(
                entity.getId(),
                entity.getAccountNumber(),
                entity.getOwnerName(),
                entity.getCurrency(),
                entity.getBalance(),
                entity.getStatus(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private TransferResponse toTransferResponse(TransferEntity transfer, List<LedgerEntryEntity> entries) {
        List<TransferResponse.LedgerEntryResponse> entryResponses = entries.stream()
                .map(e -> new TransferResponse.LedgerEntryResponse(
                        e.getId(),
                        e.getAccountId(),
                        e.getEntryType(),
                        e.getAmount(),
                        e.getCurrency(),
                        e.getBalanceAfter(),
                        e.getCreatedAt()
                ))
                .toList();
        return new TransferResponse(
                transfer.getId(),
                transfer.getSourceAccountId(),
                transfer.getDestinationAccountId(),
                transfer.getAmount(),
                transfer.getCurrency(),
                transfer.getDescription(),
                transfer.getStatus(),
                transfer.getIdempotencyKey(),
                transfer.getCorrelationId(),
                transfer.getCreatedAt(),
                entryResponses
        );
    }
}
