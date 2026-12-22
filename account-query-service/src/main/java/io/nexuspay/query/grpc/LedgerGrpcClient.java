package io.nexuspay.query.grpc;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.grpc.Context;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsRequest;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsResponse;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceRequest;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceResponse;
import io.nexuspay.grpc.ledger.v1.LedgerGrpcServiceGrpc;
import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.cache.AccountCacheService;
import io.nexuspay.query.domain.AccountProjectionEntity;
import io.nexuspay.query.repository.AccountProjectionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * gRPC client adapter for authoritative CP lookups against {@code ledger-service}.
 * Enabled when {@code nexuspay.account-query.transport=grpc} (default remains {@code rest}).
 */
@Component
@ConditionalOnProperty(name = "nexuspay.account-query.transport", havingValue = "grpc")
public class LedgerGrpcClient {

    private static final Logger log = LoggerFactory.getLogger(LedgerGrpcClient.class);

    private final LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub blockingStub;
    private final AccountCacheService accountCacheService;
    private final AccountProjectionRepository accountProjectionRepository;

    public LedgerGrpcClient(
            LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub blockingStub,
            AccountCacheService accountCacheService,
            AccountProjectionRepository accountProjectionRepository
    ) {
        this.blockingStub = blockingStub;
        this.accountCacheService = accountCacheService;
        this.accountProjectionRepository = accountProjectionRepository;
    }

    @CircuitBreaker(name = "ledgerAuthoritative", fallbackMethod = "fetchAccountBalanceFallback")
    public AccountBalanceResponse fetchAccountBalance(UUID accountId, String correlationId, String traceParent) {
        GetAccountBalanceResponse response = runWithCorrelationContext(correlationId, traceParent, () ->
                blockingStub.getAccountBalance(GetAccountBalanceRequest.newBuilder()
                        .setAccountId(accountId.toString())
                        .build()));

        return new AccountBalanceResponse(
                UUID.fromString(response.getAccountId()),
                response.getAccountNumber(),
                response.getOwnerName(),
                response.getCurrency(),
                new BigDecimal(response.getBalance()),
                response.getStatus(),
                response.getVersion(),
                Instant.parse(response.getUpdatedAt()),
                false,
                "AUTHORITATIVE_CP",
                "ledger-service-grpc"
        );
    }

    @SuppressWarnings("unused")
    public AccountBalanceResponse fetchAccountBalanceFallback(
            UUID accountId,
            String correlationId,
            String traceParent,
            Throwable cause
    ) {
        log.warn("gRPC authoritative lookup failed for account {} (falling back to AP stale projection): {}",
                accountId, cause.getMessage());

        Optional<AccountBalanceResponse> cached = accountCacheService.getBalance(accountId);
        if (cached.isPresent()) {
            return cached.get().withMetadata(true, "STALE_PROJECTION_FALLBACK", "redis-cache-stale");
        }

        AccountProjectionEntity projection = accountProjectionRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Authoritative ledger gRPC unavailable and no cached projection exists for account: " + accountId
                ));

        return new AccountBalanceResponse(
                projection.getAccountId(),
                projection.getAccountNumber(),
                projection.getOwnerName(),
                projection.getCurrency(),
                projection.getBalance(),
                projection.getStatus(),
                projection.getLedgerVersion(),
                projection.getUpdatedAt(),
                true,
                "STALE_PROJECTION_FALLBACK",
                "postgres-replica-stale"
        );
    }

    public boolean checkSufficientFunds(
            UUID accountId,
            BigDecimal amount,
            String currency,
            String correlationId,
            String traceParent
    ) {
        CheckSufficientFundsResponse response = runWithCorrelationContext(correlationId, traceParent, () ->
                blockingStub.checkSufficientFunds(CheckSufficientFundsRequest.newBuilder()
                        .setAccountId(accountId.toString())
                        .setAmount(amount.toPlainString())
                        .setCurrency(currency)
                        .build()));
        return response.getSufficient();
    }

    private <T> T runWithCorrelationContext(String correlationId, String traceParent, java.util.function.Supplier<T> call) {
        Context ctx = Context.current();
        if (correlationId != null && !correlationId.isBlank()) {
            ctx = ctx.withValue(GrpcCorrelationClientInterceptor.CORRELATION_ID_CTX, correlationId.trim());
        }
        if (traceParent != null && !traceParent.isBlank()) {
            ctx = ctx.withValue(GrpcCorrelationClientInterceptor.TRACEPARENT_CTX, traceParent.trim());
        }
        Context previous = ctx.attach();
        try {
            return call.get();
        } finally {
            ctx.detach(previous);
        }
    }
}
