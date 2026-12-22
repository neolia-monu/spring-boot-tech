package io.nexuspay.ledger.service;

import io.nexuspay.ledger.api.dto.TransferRequest;
import io.nexuspay.ledger.api.dto.TransferResult;
import jakarta.persistence.OptimisticLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Non-transactional resilience boundary demonstrating Spring Boot 4 native
 * {@link Retryable} and {@link ConcurrencyLimit}. Each retry opens a fresh DB
 * transaction in {@link LedgerService} so optimistic lock checks read the latest version.
 */
@Service
public class LedgerTransferFacade {

    private final LedgerService ledgerService;

    public LedgerTransferFacade(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @ConcurrencyLimit(limit = 64)
    @Retryable(
            includes = {ObjectOptimisticLockingFailureException.class, OptimisticLockException.class},
            maxRetries = 2,
            delay = 25,
            timeUnit = TimeUnit.MILLISECONDS
    )
    public TransferResult executeTransfer(
            TransferRequest request,
            String idempotencyKey,
            String correlationId,
            String traceParent
    ) {
        return ledgerService.executeTransfer(request, idempotencyKey, correlationId, traceParent);
    }
}
