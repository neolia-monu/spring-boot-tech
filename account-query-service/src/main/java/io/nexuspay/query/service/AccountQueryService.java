package io.nexuspay.query.service;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.api.dto.AccountStatementResponse;
import io.nexuspay.query.api.dto.LedgerAccountSnapshot;
import io.nexuspay.query.cache.AccountCacheService;
import io.nexuspay.query.client.LedgerAuthoritativeClient;
import io.nexuspay.query.domain.AccountProjectionEntity;
import io.nexuspay.query.domain.TransferHistoryProjectionEntity;
import io.nexuspay.query.repository.AccountProjectionRepository;
import io.nexuspay.query.repository.TransferHistoryProjectionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountQueryService {

    private static final Logger log = LoggerFactory.getLogger(AccountQueryService.class);

    private final AccountProjectionRepository accountProjectionRepository;
    private final TransferHistoryProjectionRepository transferHistoryRepository;
    private final AccountCacheService accountCacheService;
    private final LedgerAuthoritativeClient ledgerClient;

    public AccountQueryService(
            AccountProjectionRepository accountProjectionRepository,
            TransferHistoryProjectionRepository transferHistoryRepository,
            AccountCacheService accountCacheService,
            LedgerAuthoritativeClient ledgerClient
    ) {
        this.accountProjectionRepository = accountProjectionRepository;
        this.transferHistoryRepository = transferHistoryRepository;
        this.accountCacheService = accountCacheService;
        this.ledgerClient = ledgerClient;
    }

    @Transactional(readOnly = true)
    public AccountBalanceResponse getBalance(UUID accountId) {
        Optional<AccountBalanceResponse> cached = accountCacheService.getBalance(accountId);
        if (cached.isPresent()) {
            return cached.get().withMetadata(false, "CACHE_HIT", "redis-cache");
        }

        AccountProjectionEntity projection = accountProjectionRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account projection not found: " + accountId));
        accountCacheService.warmBalance(projection);
        return toBalanceResponse(projection, false, "DB_FALLBACK_CACHED", "postgres-replica");
    }

    @Transactional(readOnly = true)
    public AccountStatementResponse getStatement(UUID accountId) {
        Optional<AccountStatementResponse> cached = accountCacheService.getStatement(accountId);
        if (cached.isPresent()) {
            return cached.get().withMetadata(false, "CACHE_HIT", "redis-cache");
        }

        AccountProjectionEntity projection = accountProjectionRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account projection not found: " + accountId));
        List<TransferHistoryProjectionEntity> history = transferHistoryRepository.findByAccountIdOrderByOccurredAtDesc(accountId);
        List<AccountStatementResponse.StatementEntry> entries = history.stream()
                .map(h -> new AccountStatementResponse.StatementEntry(
                        h.getId(),
                        h.getTransferId(),
                        h.getCounterpartyAccountId(),
                        h.getDirection(),
                        h.getAmount(),
                        h.getCurrency(),
                        h.getBalanceAfter(),
                        h.getDescription(),
                        h.getCorrelationId(),
                        h.getOccurredAt()
                ))
                .toList();

        AccountStatementResponse response = new AccountStatementResponse(
                projection.getAccountId(),
                projection.getAccountNumber(),
                projection.getOwnerName(),
                projection.getCurrency(),
                projection.getBalance(),
                projection.getLedgerVersion(),
                false,
                "DB_FALLBACK_CACHED",
                "postgres-replica",
                entries
        );
        accountCacheService.putStatement(response);
        return response;
    }

    @CircuitBreaker(name = "ledgerAuthoritative", fallbackMethod = "authoritativeFallback")
    @Bulkhead(name = "ledgerAuthoritative")
    public AccountBalanceResponse getAuthoritativeBalance(UUID accountId, String correlationId, String traceParent) {
        LedgerAccountSnapshot snapshot = ledgerClient.fetchAccount(accountId, correlationId, traceParent);
        return new AccountBalanceResponse(
                snapshot.id(),
                snapshot.accountNumber(),
                snapshot.ownerName(),
                snapshot.currency(),
                snapshot.balance(),
                snapshot.status(),
                snapshot.version(),
                snapshot.updatedAt(),
                false,
                "AUTHORITATIVE_CP",
                "ledger-service"
        );
    }

    @SuppressWarnings("unused")
    public AccountBalanceResponse authoritativeFallback(UUID accountId, String correlationId, String traceParent, Throwable cause) {
        log.warn("Authoritative ledger lookup failed for account {} (falling back to AP stale projection): {}",
                accountId, cause.getMessage());

        Optional<AccountBalanceResponse> cached = accountCacheService.getBalance(accountId);
        if (cached.isPresent()) {
            return cached.get().withMetadata(true, "STALE_PROJECTION_FALLBACK", "redis-cache-stale");
        }

        AccountProjectionEntity projection = accountProjectionRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Authoritative ledger unavailable and no cached projection exists for account: " + accountId
                ));
        return toBalanceResponse(projection, true, "STALE_PROJECTION_FALLBACK", "postgres-replica-stale");
    }

    private AccountBalanceResponse toBalanceResponse(
            AccountProjectionEntity entity,
            boolean stale,
            String freshness,
            String source
    ) {
        return new AccountBalanceResponse(
                entity.getAccountId(),
                entity.getAccountNumber(),
                entity.getOwnerName(),
                entity.getCurrency(),
                entity.getBalance(),
                entity.getStatus(),
                entity.getLedgerVersion(),
                entity.getUpdatedAt(),
                stale,
                freshness,
                source
        );
    }
}
