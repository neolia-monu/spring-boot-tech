package io.nexuspay.ledger.service;

import io.nexuspay.common.error.IdempotencyConflictException;
import io.nexuspay.common.error.InsufficientFundsException;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.api.dto.CreateAccountRequest;
import io.nexuspay.ledger.api.dto.TransferRequest;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerServiceUnitTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private LedgerEntryRepository ledgerEntryRepository;
    @Mock
    private IdempotencyKeyRepository idempotencyKeyRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private LedgerService ledgerService;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerService(
                accountRepository,
                transferRepository,
                ledgerEntryRepository,
                idempotencyKeyRepository,
                outboxEventRepository,
                jsonMapper,
                Topics.LEDGER_EVENTS_V1,
                24
        );
    }

    @Test
    void createAccountPersistsAccountAndAccountCreatedOutboxEvent() {
        when(accountRepository.existsByAccountNumber("ACC-1001")).thenReturn(false);
        when(accountRepository.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(outboxEventRepository.save(any(OutboxEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = ledgerService.createAccount(
                new CreateAccountRequest("ACC-1001", "Alice", "USD", new BigDecimal("500.00")),
                "corr-1",
                "00-trace-01"
        );

        assertThat(response.accountNumber()).isEqualTo("ACC-1001");
        assertThat(response.balance()).isEqualByComparingTo("500.0000");

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getTopic()).isEqualTo(Topics.LEDGER_EVENTS_V1);
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo("ACCOUNT_CREATED");
        assertThat(outboxCaptor.getValue().getCorrelationId()).isEqualTo("corr-1");
        assertThat(outboxCaptor.getValue().getTraceParent()).isEqualTo("00-trace-01");
    }

    @Test
    void executeTransferConservesDoubleEntryBalanceAndWritesOutboxAndIdempotency() {
        UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID destId = UUID.fromString("00000000-0000-0000-0000-000000000002");

        AccountEntity source = AccountEntity.create(sourceId, "ACC-SRC", "Alice", "USD", new BigDecimal("1000.0000"));
        AccountEntity dest = AccountEntity.create(destId, "ACC-DST", "Bob", "USD", new BigDecimal("250.0000"));

        when(idempotencyKeyRepository.findById("idem-1")).thenReturn(Optional.empty());
        when(accountRepository.findById(sourceId)).thenReturn(Optional.of(source));
        when(accountRepository.findById(destId)).thenReturn(Optional.of(dest));
        when(accountRepository.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transferRepository.save(any(TransferEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerEntryRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(outboxEventRepository.save(any(OutboxEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(idempotencyKeyRepository.save(any(IdempotencyKeyEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TransferRequest request = new TransferRequest(sourceId, destId, new BigDecimal("175.50"), "USD", "Invoice #42");
        TransferResult result = ledgerService.executeTransfer(request, "idem-1", "corr-tx-1", "00-trace-tx-01");

        assertThat(result.replayed()).isFalse();
        assertThat(result.responseStatus()).isEqualTo(201);
        assertThat(source.getBalance()).isEqualByComparingTo("824.5000");
        assertThat(dest.getBalance()).isEqualByComparingTo("425.5000");
        assertThat(source.getBalance().add(dest.getBalance())).isEqualByComparingTo("1250.0000");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LedgerEntryEntity>> entriesCaptor = ArgumentCaptor.forClass(List.class);
        verify(ledgerEntryRepository).saveAll(entriesCaptor.capture());
        List<LedgerEntryEntity> entries = entriesCaptor.getValue();
        assertThat(entries).hasSize(2);
        BigDecimal totalDebits = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.DEBIT)
                .map(LedgerEntryEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredits = entries.stream()
                .filter(e -> e.getEntryType() == EntryType.CREDIT)
                .map(LedgerEntryEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalDebits).isEqualByComparingTo("175.5000");
        assertThat(totalCredits).isEqualByComparingTo("175.5000");

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo("TRANSFER_POSTED");
        assertThat(outboxCaptor.getValue().getTopic()).isEqualTo(Topics.LEDGER_EVENTS_V1);

        verify(idempotencyKeyRepository).save(any(IdempotencyKeyEntity.class));
    }

    @Test
    void executeTransferReplaysStoredResponseForMatchingIdempotencyKey() {
        UUID sourceId = UUID.randomUUID();
        UUID destId = UUID.randomUUID();
        TransferRequest request = new TransferRequest(sourceId, destId, new BigDecimal("50.00"), "USD", "Rent");
        String hash = RequestHasher.sha256Transfer(request);
        String storedBody = "{\"transferId\":\"11111111-1111-1111-1111-111111111111\",\"status\":\"POSTED\"}";

        IdempotencyKeyEntity existing = new IdempotencyKeyEntity(
                "idem-replay",
                hash,
                201,
                storedBody,
                Instant.now(),
                Instant.now().plus(24, ChronoUnit.HOURS)
        );
        when(idempotencyKeyRepository.findById("idem-replay")).thenReturn(Optional.of(existing));

        TransferResult result = ledgerService.executeTransfer(request, "idem-replay", "corr-2", null);

        assertThat(result.replayed()).isTrue();
        assertThat(result.responseStatus()).isEqualTo(201);
        assertThat(result.rawResponseBody()).isEqualTo(storedBody);
        verify(accountRepository, never()).save(any());
        verify(transferRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void executeTransferThrowsConflictWhenIdempotencyKeyReusedWithDifferentPayload() {
        UUID sourceId = UUID.randomUUID();
        UUID destId = UUID.randomUUID();
        TransferRequest original = new TransferRequest(sourceId, destId, new BigDecimal("50.00"), "USD", "Rent");
        TransferRequest modified = new TransferRequest(sourceId, destId, new BigDecimal("99.00"), "USD", "Rent");

        IdempotencyKeyEntity existing = new IdempotencyKeyEntity(
                "idem-clash",
                RequestHasher.sha256Transfer(original),
                201,
                "{}",
                Instant.now(),
                Instant.now().plus(24, ChronoUnit.HOURS)
        );
        when(idempotencyKeyRepository.findById("idem-clash")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> ledgerService.executeTransfer(modified, "idem-clash", "corr-3", null))
                .isInstanceOf(IdempotencyConflictException.class);
        verify(accountRepository, never()).save(any());
    }

    @Test
    void executeTransferRejectsInsufficientFundsWithoutSideEffects() {
        UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID destId = UUID.fromString("00000000-0000-0000-0000-000000000002");

        AccountEntity source = AccountEntity.create(sourceId, "ACC-LOW", "Alice", "USD", new BigDecimal("10.0000"));
        AccountEntity dest = AccountEntity.create(destId, "ACC-DST", "Bob", "USD", new BigDecimal("50.0000"));

        when(idempotencyKeyRepository.findById("idem-poor")).thenReturn(Optional.empty());
        when(accountRepository.findById(sourceId)).thenReturn(Optional.of(source));
        when(accountRepository.findById(destId)).thenReturn(Optional.of(dest));

        TransferRequest request = new TransferRequest(sourceId, destId, new BigDecimal("25.00"), "USD", "Overdraft");

        assertThatThrownBy(() -> ledgerService.executeTransfer(request, "idem-poor", "corr-4", null))
                .isInstanceOf(InsufficientFundsException.class);
        verify(transferRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
        verify(idempotencyKeyRepository, never()).save(any());
    }

    @Test
    void executeTransferRejectsSameAccountAndCurrencyMismatch() {
        UUID id = UUID.randomUUID();
        when(idempotencyKeyRepository.findById("idem-same")).thenReturn(Optional.empty());

        TransferRequest sameAccount = new TransferRequest(id, id, new BigDecimal("10.00"), "USD", "Self");
        assertThatThrownBy(() -> ledgerService.executeTransfer(sameAccount, "idem-same", "corr-5", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different");

        UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID destId = UUID.fromString("00000000-0000-0000-0000-000000000020");
        AccountEntity source = AccountEntity.create(sourceId, "ACC-USD", "Alice", "USD", new BigDecimal("100.0000"));
        AccountEntity dest = AccountEntity.create(destId, "ACC-EUR", "Bob", "EUR", new BigDecimal("100.0000"));
        when(idempotencyKeyRepository.findById("idem-fx")).thenReturn(Optional.empty());
        when(accountRepository.findById(sourceId)).thenReturn(Optional.of(source));
        when(accountRepository.findById(destId)).thenReturn(Optional.of(dest));

        TransferRequest mismatch = new TransferRequest(sourceId, destId, new BigDecimal("10.00"), "USD", "FX");
        assertThatThrownBy(() -> ledgerService.executeTransfer(mismatch, "idem-fx", "corr-6", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
    }
}
