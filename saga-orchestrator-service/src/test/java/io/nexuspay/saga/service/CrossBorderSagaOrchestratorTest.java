package io.nexuspay.saga.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.nexuspay.common.error.IdempotencyConflictException;
import io.nexuspay.saga.api.dto.CrossBorderSagaRequest;
import io.nexuspay.saga.api.dto.CrossBorderSagaResponse;
import io.nexuspay.saga.domain.CrossBorderSagaEntity;
import io.nexuspay.saga.domain.SagaIdempotencyKeyEntity;
import io.nexuspay.saga.domain.SagaStatus;
import io.nexuspay.saga.domain.SagaStepLogEntity;
import io.nexuspay.saga.participant.ExternalRailParticipant;
import io.nexuspay.saga.participant.FxQuoteParticipant;
import io.nexuspay.saga.participant.FxQuoteResult;
import io.nexuspay.saga.participant.LedgerParticipant;
import io.nexuspay.saga.participant.ResilientExternalRailGateway;
import io.nexuspay.saga.repository.CrossBorderSagaRepository;
import io.nexuspay.saga.repository.SagaIdempotencyKeyRepository;
import io.nexuspay.saga.repository.SagaStepLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CrossBorderSagaOrchestratorTest {

    @Mock
    private CrossBorderSagaRepository sagaRepository;

    @Mock
    private SagaStepLogRepository stepLogRepository;

    @Mock
    private SagaIdempotencyKeyRepository idempotencyKeyRepository;

    @Mock
    private FxQuoteParticipant fxQuoteParticipant;

    @Mock
    private LedgerParticipant ledgerParticipant;

    @Mock
    private ExternalRailParticipant externalRailParticipant;

    @Mock
    private SagaEventPublisher sagaEventPublisher;

    private Map<UUID, CrossBorderSagaEntity> sagas;
    private Map<String, SagaIdempotencyKeyEntity> keys;
    private List<SagaStepLogEntity> logs;
    private CrossBorderSagaOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        sagas = new LinkedHashMap<>();
        keys = new LinkedHashMap<>();
        logs = new ArrayList<>();

        lenient().when(sagaRepository.save(any(CrossBorderSagaEntity.class))).thenAnswer(inv -> {
            CrossBorderSagaEntity e = inv.getArgument(0);
            sagas.put(e.getId(), e);
            return e;
        });
        lenient().when(sagaRepository.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(sagas.get(inv.getArgument(0))));
        lenient().when(idempotencyKeyRepository.findById(any(String.class))).thenAnswer(inv -> Optional.ofNullable(keys.get(inv.getArgument(0))));
        lenient().when(idempotencyKeyRepository.save(any(SagaIdempotencyKeyEntity.class))).thenAnswer(inv -> {
            SagaIdempotencyKeyEntity e = inv.getArgument(0);
            keys.put(e.getIdempotencyKey(), e);
            return e;
        });
        lenient().when(stepLogRepository.save(any(SagaStepLogEntity.class))).thenAnswer(inv -> {
            SagaStepLogEntity e = inv.getArgument(0);
            logs.add(e);
            return e;
        });
        lenient().when(stepLogRepository.findBySagaIdOrderByExecutedAtAsc(any(UUID.class)))
                .thenAnswer(inv -> logs.stream().filter(l -> l.getSagaId().equals(inv.getArgument(0))).toList());

        ResilientExternalRailGateway railGateway = new ResilientExternalRailGateway(externalRailParticipant);
        orchestrator = new CrossBorderSagaOrchestrator(
                sagaRepository,
                stepLogRepository,
                idempotencyKeyRepository,
                fxQuoteParticipant,
                ledgerParticipant,
                railGateway,
                sagaEventPublisher,
                new SimpleMeterRegistry()
        );
    }

    @Test
    void happyPathCompletesAllForwardStepsAndPublishesCompletedEvent() {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        CrossBorderSagaRequest req = new CrossBorderSagaRequest(src, dst, new BigDecimal("1000.00"), "USD", "EUR", "Invoice", null);

        when(fxQuoteParticipant.reserveQuote(any(), eq("USD"), eq("EUR"), eq(new BigDecimal("1000.00")), any()))
                .thenReturn(new FxQuoteResult("fx-quote-1", new BigDecimal("0.920000"), new BigDecimal("920.0000")));
        when(ledgerParticipant.debit(any(), eq(src), eq(new BigDecimal("1000.00")), eq("USD"), any(), any()))
                .thenReturn("ledger-debit-1");
        when(externalRailParticipant.clear(any(), eq(dst), eq(new BigDecimal("920.0000")), eq("EUR"), eq("fx-quote-1"), any()))
                .thenReturn("rail-clear-1");

        CrossBorderSagaResponse response = orchestrator.startCrossBorderSaga(req, "idem-happy-1", "corr-1", "00-tp-1");

        assertThat(response.status()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(response.fxQuoteId()).isEqualTo("fx-quote-1");
        assertThat(response.ledgerDebitRef()).isEqualTo("ledger-debit-1");
        assertThat(response.externalRailRef()).isEqualTo("rail-clear-1");
        assertThat(response.convertedAmount()).isEqualByComparingTo("920.0000");

        verify(ledgerParticipant).debit(eq(response.id()), eq(src), eq(new BigDecimal("1000.00")), eq("USD"), eq("saga-" + response.id() + "-debit"), eq(null));
        verify(sagaEventPublisher).publishSagaEvent(eq("SAGA_COMPLETED"), any(CrossBorderSagaEntity.class));
        verify(fxQuoteParticipant, never()).releaseQuote(any(), any());
        verify(ledgerParticipant, never()).refund(any(), any(), any(), any(), any());
        verify(externalRailParticipant, never()).cancel(any(), any());
    }

    @Test
    void failureAtDebitReleasesFxQuoteWithoutRefundingOrCancellingRail() {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        CrossBorderSagaRequest req = new CrossBorderSagaRequest(src, dst, new BigDecimal("500.00"), "USD", "GBP", "Payroll", null);

        when(fxQuoteParticipant.reserveQuote(any(), eq("USD"), eq("GBP"), eq(new BigDecimal("500.00")), any()))
                .thenReturn(new FxQuoteResult("fx-quote-2", new BigDecimal("0.790000"), new BigDecimal("395.0000")));
        when(ledgerParticipant.debit(any(), eq(src), eq(new BigDecimal("500.00")), eq("USD"), any(), any()))
                .thenThrow(new IllegalStateException("Insufficient source balance"));

        CrossBorderSagaResponse response = orchestrator.startCrossBorderSaga(req, "idem-fail-debit", "corr-2", "00-tp-2");

        assertThat(response.status()).isEqualTo(SagaStatus.COMPENSATED.name());
        assertThat(response.failureReason()).contains("Insufficient source balance");

        verify(fxQuoteParticipant).releaseQuote("fx-quote-2", response.id());
        verify(ledgerParticipant, never()).refund(any(), any(), any(), any(), any());
        verify(externalRailParticipant, never()).cancel(any(), any());
        verify(sagaEventPublisher).publishSagaEvent(eq("SAGA_COMPENSATED"), any(CrossBorderSagaEntity.class));
    }

    @Test
    void failureAtExternalRailRefundsLedgerAndReleasesFxQuoteInReverseOrder() {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        CrossBorderSagaRequest req = new CrossBorderSagaRequest(src, dst, new BigDecimal("750.00"), "USD", "EUR", "Wire", null);

        when(fxQuoteParticipant.reserveQuote(any(), eq("USD"), eq("EUR"), eq(new BigDecimal("750.00")), any()))
                .thenReturn(new FxQuoteResult("fx-quote-3", new BigDecimal("0.920000"), new BigDecimal("690.0000")));
        when(ledgerParticipant.debit(any(), eq(src), eq(new BigDecimal("750.00")), eq("USD"), any(), any()))
                .thenReturn("ledger-debit-3");
        when(externalRailParticipant.clear(any(), eq(dst), eq(new BigDecimal("690.0000")), eq("EUR"), eq("fx-quote-3"), any()))
                .thenThrow(new IllegalStateException("SWIFT gateway timeout"));
        when(ledgerParticipant.refund(any(), eq(src), eq(new BigDecimal("750.00")), eq("USD"), any()))
                .thenReturn("ledger-refund-3");

        CrossBorderSagaResponse response = orchestrator.startCrossBorderSaga(req, "idem-fail-rail", "corr-3", "00-tp-3");

        assertThat(response.status()).isEqualTo(SagaStatus.COMPENSATED.name());
        assertThat(response.ledgerRefundRef()).isEqualTo("ledger-refund-3");

        InOrder order = inOrder(ledgerParticipant, fxQuoteParticipant, sagaEventPublisher);
        order.verify(ledgerParticipant).refund(response.id(), src, new BigDecimal("750.00"), "USD", "saga-" + response.id() + "-refund");
        order.verify(fxQuoteParticipant).releaseQuote("fx-quote-3", response.id());
        order.verify(sagaEventPublisher).publishSagaEvent(eq("SAGA_COMPENSATED"), any(CrossBorderSagaEntity.class));
        verify(externalRailParticipant, never()).cancel(any(), any());
    }

    @Test
    void failureAfterRailClearRunsFullReverseCompensationIncludingCancelRail() {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        CrossBorderSagaRequest req = new CrossBorderSagaRequest(src, dst, new BigDecimal("900.00"), "USD", "JPY", "Vendor", "COMPLETE_SETTLEMENT");

        when(fxQuoteParticipant.reserveQuote(any(), eq("USD"), eq("JPY"), eq(new BigDecimal("900.00")), any()))
                .thenReturn(new FxQuoteResult("fx-quote-4", new BigDecimal("150.000000"), new BigDecimal("135000.0000")));
        when(ledgerParticipant.debit(any(), eq(src), eq(new BigDecimal("900.00")), eq("USD"), any(), any()))
                .thenReturn("ledger-debit-4");
        when(externalRailParticipant.clear(any(), eq(dst), eq(new BigDecimal("135000.0000")), eq("JPY"), eq("fx-quote-4"), any()))
                .thenReturn("rail-clear-4");
        when(ledgerParticipant.refund(any(), eq(src), eq(new BigDecimal("900.00")), eq("USD"), any()))
                .thenReturn("ledger-refund-4");

        CrossBorderSagaResponse response = orchestrator.startCrossBorderSaga(req, "idem-fail-complete", "corr-4", "00-tp-4");

        assertThat(response.status()).isEqualTo(SagaStatus.COMPENSATED.name());
        InOrder order = inOrder(externalRailParticipant, ledgerParticipant, fxQuoteParticipant, sagaEventPublisher);
        order.verify(externalRailParticipant).cancel("rail-clear-4", response.id());
        order.verify(ledgerParticipant).refund(response.id(), src, new BigDecimal("900.00"), "USD", "saga-" + response.id() + "-refund");
        order.verify(fxQuoteParticipant).releaseQuote("fx-quote-4", response.id());
        order.verify(sagaEventPublisher).publishSagaEvent(eq("SAGA_COMPENSATED"), any(CrossBorderSagaEntity.class));
    }

    @Test
    void idempotencyKeyReplaysMatchingRequestAndRejectsConflictingPayload() {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        CrossBorderSagaRequest req = new CrossBorderSagaRequest(src, dst, new BigDecimal("250.00"), "USD", "EUR", "Same", null);

        when(fxQuoteParticipant.reserveQuote(any(), eq("USD"), eq("EUR"), eq(new BigDecimal("250.00")), any()))
                .thenReturn(new FxQuoteResult("fx-quote-idem", new BigDecimal("0.920000"), new BigDecimal("230.0000")));
        when(ledgerParticipant.debit(any(), eq(src), eq(new BigDecimal("250.00")), eq("USD"), any(), any()))
                .thenReturn("ledger-debit-idem");
        when(externalRailParticipant.clear(any(), eq(dst), eq(new BigDecimal("230.0000")), eq("EUR"), eq("fx-quote-idem"), any()))
                .thenReturn("rail-clear-idem");

        CrossBorderSagaResponse first = orchestrator.startCrossBorderSaga(req, "idem-replay-key", "corr-5", null);
        CrossBorderSagaResponse replay = orchestrator.startCrossBorderSaga(req, "idem-replay-key", "corr-5-dup", null);

        assertThat(replay.id()).isEqualTo(first.id());
        verify(fxQuoteParticipant).reserveQuote(any(), any(), any(), any(), any());

        CrossBorderSagaRequest conflicting = new CrossBorderSagaRequest(src, dst, new BigDecimal("999.00"), "USD", "EUR", "Changed", null);
        assertThatThrownBy(() -> orchestrator.startCrossBorderSaga(conflicting, "idem-replay-key", "corr-6", null))
                .isInstanceOf(IdempotencyConflictException.class);
    }
}
