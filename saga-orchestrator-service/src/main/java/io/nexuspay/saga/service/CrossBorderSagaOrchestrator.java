package io.nexuspay.saga.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.IdempotencyConflictException;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.saga.api.dto.CrossBorderSagaRequest;
import io.nexuspay.saga.api.dto.CrossBorderSagaResponse;
import io.nexuspay.saga.domain.CrossBorderSagaEntity;
import io.nexuspay.saga.domain.SagaIdempotencyKeyEntity;
import io.nexuspay.saga.domain.SagaStatus;
import io.nexuspay.saga.domain.SagaStepLogEntity;
import io.nexuspay.saga.participant.FxQuoteParticipant;
import io.nexuspay.saga.participant.FxQuoteResult;
import io.nexuspay.saga.participant.LedgerParticipant;
import io.nexuspay.saga.participant.ResilientExternalRailGateway;
import io.nexuspay.saga.repository.CrossBorderSagaRepository;
import io.nexuspay.saga.repository.SagaIdempotencyKeyRepository;
import io.nexuspay.saga.repository.SagaStepLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class CrossBorderSagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(CrossBorderSagaOrchestrator.class);

    private final CrossBorderSagaRepository sagaRepository;
    private final SagaStepLogRepository stepLogRepository;
    private final SagaIdempotencyKeyRepository idempotencyKeyRepository;
    private final FxQuoteParticipant fxQuoteParticipant;
    private final LedgerParticipant ledgerParticipant;
    private final ResilientExternalRailGateway externalRailGateway;
    private final SagaEventPublisher sagaEventPublisher;
    private final MeterRegistry meterRegistry;

    public CrossBorderSagaOrchestrator(
            CrossBorderSagaRepository sagaRepository,
            SagaStepLogRepository stepLogRepository,
            SagaIdempotencyKeyRepository idempotencyKeyRepository,
            FxQuoteParticipant fxQuoteParticipant,
            LedgerParticipant ledgerParticipant,
            ResilientExternalRailGateway externalRailGateway,
            SagaEventPublisher sagaEventPublisher,
            MeterRegistry meterRegistry
    ) {
        this.sagaRepository = sagaRepository;
        this.stepLogRepository = stepLogRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.fxQuoteParticipant = fxQuoteParticipant;
        this.ledgerParticipant = ledgerParticipant;
        this.externalRailGateway = externalRailGateway;
        this.sagaEventPublisher = sagaEventPublisher;
        this.meterRegistry = meterRegistry;
    }

    public CrossBorderSagaResponse startCrossBorderSaga(
            CrossBorderSagaRequest request,
            String rawIdempotencyKey,
            String correlationId,
            String traceParent
    ) {
        String idempotencyKey = CorrelationHeaders.resolveOrGenerate(rawIdempotencyKey);
        String resolvedCorr = CorrelationHeaders.resolveOrGenerate(correlationId);
        String fingerprint = fingerprint(request);

        Optional<SagaIdempotencyKeyEntity> existingKey = idempotencyKeyRepository.findById(idempotencyKey);
        if (existingKey.isPresent()) {
            SagaIdempotencyKeyEntity record = existingKey.get();
            if (!record.getRequestFingerprint().equals(fingerprint)) {
                throw new IdempotencyConflictException(
                        "Idempotency key '" + idempotencyKey + "' was already used with a different request payload."
                );
            }
            return getSaga(record.getSagaId());
        }

        UUID sagaId = UUID.randomUUID();
        CrossBorderSagaEntity saga = new CrossBorderSagaEntity(
                sagaId,
                idempotencyKey,
                request.sourceAccountId(),
                request.destinationAccountId(),
                request.amount(),
                request.sourceCurrency().toUpperCase(),
                request.targetCurrency().toUpperCase(),
                request.description(),
                resolvedCorr,
                traceParent,
                Instant.now()
        );
        saga = sagaRepository.save(saga);
        idempotencyKeyRepository.save(new SagaIdempotencyKeyEntity(idempotencyKey, sagaId, fingerprint, Instant.now()));

        saga = executeForward(saga, request.simulateFailureStep());
        meterRegistry.counter("nexuspay_sagas_total", "status", saga.getStatus().name()).increment();
        return toResponse(saga);
    }

    public CrossBorderSagaResponse getSaga(UUID sagaId) {
        CrossBorderSagaEntity saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new ResourceNotFoundException("Cross-border saga not found: " + sagaId));
        return toResponse(saga);
    }

    public List<CrossBorderSagaResponse> listSagas() {
        return sagaRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toResponse)
                .toList();
    }

    public CrossBorderSagaResponse recoverSaga(UUID sagaId) {
        CrossBorderSagaEntity saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new ResourceNotFoundException("Cross-border saga not found: " + sagaId));

        if (saga.getStatus() == SagaStatus.COMPLETED || saga.getStatus() == SagaStatus.COMPENSATED) {
            return toResponse(saga);
        }

        if (saga.getStatus() == SagaStatus.COMPENSATING || saga.getStatus() == SagaStatus.COMPENSATION_FAILED) {
            saga = compensate(saga, saga.getCurrentStep(), saga.getFailureReason() != null ? saga.getFailureReason() : "Recovered compensation");
            return toResponse(saga);
        }

        // Resume incomplete forward saga safely from durable state
        saga = executeForward(saga, null);
        return toResponse(saga);
    }

    private CrossBorderSagaEntity executeForward(CrossBorderSagaEntity saga, String simulateFailureStep) {
        String activeStep = "RESERVE_FX_QUOTE";
        try {
            if (saga.getFxQuoteId() == null) {
                activeStep = "RESERVE_FX_QUOTE";
                FxQuoteResult quote = fxQuoteParticipant.reserveQuote(
                        saga.getId(), saga.getSourceCurrency(), saga.getTargetCurrency(), saga.getAmount(), simulateFailureStep
                );
                saga.recordFxQuote(quote.quoteId(), quote.fxRate(), quote.convertedAmount());
                saga = sagaRepository.save(saga);
                logStep(saga, activeStep, "FORWARD", "SUCCEEDED", quote.quoteId(), null,
                        "Reserved FX rate " + quote.fxRate() + " (" + quote.convertedAmount() + " " + saga.getTargetCurrency() + ")");
            }

            if (saga.getLedgerDebitRef() == null) {
                activeStep = "DEBIT_SOURCE_LEDGER";
                String debitKey = "saga-" + saga.getId() + "-debit";
                String debitRef = ledgerParticipant.debit(
                        saga.getId(), saga.getSourceAccountId(), saga.getAmount(), saga.getSourceCurrency(), debitKey, simulateFailureStep
                );
                saga.recordLedgerDebit(debitRef);
                saga = sagaRepository.save(saga);
                logStep(saga, activeStep, "FORWARD", "SUCCEEDED", debitRef, debitKey,
                        "Debited " + saga.getAmount() + " " + saga.getSourceCurrency());
            }

            if (saga.getExternalRailRef() == null) {
                activeStep = "CLEAR_EXTERNAL_RAIL";
                String railRef = externalRailGateway.clearWithResilience(
                        saga.getId(), saga.getDestinationAccountId(), saga.getConvertedAmount(),
                        saga.getTargetCurrency(), saga.getFxQuoteId(), simulateFailureStep
                );
                saga.recordExternalRailCleared(railRef);
                saga = sagaRepository.save(saga);
                logStep(saga, activeStep, "FORWARD", "SUCCEEDED", railRef, null,
                        "Cleared " + saga.getConvertedAmount() + " " + saga.getTargetCurrency());
            }

            activeStep = "COMPLETE_SETTLEMENT";
            if ("COMPLETE_SETTLEMENT".equalsIgnoreCase(simulateFailureStep)) {
                throw new IllegalStateException("Simulated final settlement failure after external rail clear");
            }
            saga.markCompleted();
            saga = sagaRepository.save(saga);
            logStep(saga, activeStep, "FORWARD", "SUCCEEDED", saga.getExternalRailRef(), null,
                    "Cross-border settlement completed");
            sagaEventPublisher.publishSagaEvent("SAGA_COMPLETED", saga);
            return saga;
        } catch (Exception ex) {
            log.warn("Saga {} failed at step {}: {}", saga.getId(), activeStep, ex.getMessage());
            logStep(saga, activeStep, "FORWARD", "FAILED", null, null, ex.getMessage());
            return compensate(saga, activeStep, ex.getMessage());
        }
    }

    private CrossBorderSagaEntity compensate(CrossBorderSagaEntity saga, String failedStep, String reason) {
        saga.markCompensating(failedStep, reason);
        saga = sagaRepository.save(saga);

        try {
            if (saga.getExternalRailRef() != null) {
                externalRailGateway.cancelRail(saga.getExternalRailRef(), saga.getId());
                logStep(saga, "CANCEL_EXTERNAL_RAIL", "COMPENSATION", "SUCCEEDED", saga.getExternalRailRef(), null,
                        "Cancelled external rail clearing");
            }

            if (saga.getLedgerDebitRef() != null && saga.getLedgerRefundRef() == null) {
                String refundKey = "saga-" + saga.getId() + "-refund";
                String refundRef = ledgerParticipant.refund(
                        saga.getId(), saga.getSourceAccountId(), saga.getAmount(), saga.getSourceCurrency(), refundKey
                );
                saga.recordLedgerRefund(refundRef);
                saga = sagaRepository.save(saga);
                logStep(saga, "REFUND_SOURCE_LEDGER", "COMPENSATION", "SUCCEEDED", refundRef, refundKey,
                        "Refunded " + saga.getAmount() + " " + saga.getSourceCurrency());
            }

            if (saga.getFxQuoteId() != null) {
                fxQuoteParticipant.releaseQuote(saga.getFxQuoteId(), saga.getId());
                logStep(saga, "RELEASE_FX_QUOTE", "COMPENSATION", "SUCCEEDED", saga.getFxQuoteId(), null,
                        "Released FX quote reservation");
            }

            saga.markCompensated();
            saga = sagaRepository.save(saga);
            sagaEventPublisher.publishSagaEvent("SAGA_COMPENSATED", saga);
            return saga;
        } catch (Exception ex) {
            log.error("Compensation failed for saga {}: {}", saga.getId(), ex.getMessage(), ex);
            saga.markCompensationFailed(ex.getMessage());
            saga = sagaRepository.save(saga);
            logStep(saga, "COMPENSATION", "COMPENSATION", "FAILED", null, null, ex.getMessage());
            return saga;
        }
    }

    private void logStep(
            CrossBorderSagaEntity saga,
            String stepName,
            String stepType,
            String status,
            String externalRef,
            String idempotencyKey,
            String detail
    ) {
        stepLogRepository.save(new SagaStepLogEntity(
                UUID.randomUUID(),
                saga.getId(),
                stepName,
                stepType,
                status,
                externalRef,
                idempotencyKey,
                detail,
                saga.getCorrelationId(),
                saga.getTraceParent(),
                Instant.now()
        ));
    }

    private CrossBorderSagaResponse toResponse(CrossBorderSagaEntity saga) {
        List<SagaStepLogEntity> logs = stepLogRepository.findBySagaIdOrderByExecutedAtAsc(saga.getId());
        return CrossBorderSagaResponse.from(saga, logs);
    }

    private String fingerprint(CrossBorderSagaRequest request) {
        try {
            String canonical = String.join("|",
                    String.valueOf(request.sourceAccountId()),
                    String.valueOf(request.destinationAccountId()),
                    request.amount().stripTrailingZeros().toPlainString(),
                    request.sourceCurrency().toUpperCase(),
                    request.targetCurrency().toUpperCase(),
                    request.description() == null ? "" : request.description()
            );
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute request fingerprint", ex);
        }
    }
}
