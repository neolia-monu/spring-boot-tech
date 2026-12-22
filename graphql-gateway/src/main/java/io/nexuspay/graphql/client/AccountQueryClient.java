package io.nexuspay.graphql.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.graphql.model.AccountView;
import io.nexuspay.graphql.model.StatementEntryView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class AccountQueryClient {

    private static final Logger log = LoggerFactory.getLogger(AccountQueryClient.class);

    private final RestClient restClient;

    public AccountQueryClient(@Qualifier("accountQueryRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @CircuitBreaker(name = "accountQuery", fallbackMethod = "getAccountFallback")
    public AccountView getAccount(UUID accountId) {
        try {
            AccountBalancePayload payload = restClient.get()
                    .uri("/api/v1/accounts/{id}/balance", accountId)
                    .retrieve()
                    .body(AccountBalancePayload.class);
            if (payload == null) {
                throw new IllegalStateException("Empty balance response for account " + accountId);
            }
            return new AccountView(
                    payload.accountId().toString(),
                    payload.accountNumber(),
                    payload.ownerName(),
                    payload.currency(),
                    payload.balance() != null ? payload.balance().toPlainString() : "0.0000",
                    payload.status(),
                    payload.ledgerVersion(),
                    payload.updatedAt() != null ? payload.updatedAt().toString() : null,
                    payload.stale(),
                    payload.dataFreshness(),
                    payload.source()
            );
        } catch (HttpClientErrorException.NotFound ex) {
            return null;
        }
    }

    @CircuitBreaker(name = "accountQuery", fallbackMethod = "getStatementEntriesFallback")
    public List<StatementEntryView> getStatementEntries(UUID accountId) {
        try {
            AccountStatementPayload payload = restClient.get()
                    .uri("/api/v1/accounts/{id}/statement", accountId)
                    .retrieve()
                    .body(AccountStatementPayload.class);
            if (payload == null || payload.entries() == null) {
                return List.of();
            }
            return payload.entries().stream()
                    .map(entry -> new StatementEntryView(
                            entry.id().toString(),
                            entry.transferId().toString(),
                            entry.counterpartyAccountId() != null ? entry.counterpartyAccountId().toString() : null,
                            entry.direction(),
                            entry.amount() != null ? entry.amount().toPlainString() : "0.0000",
                            entry.currency(),
                            entry.balanceAfter() != null ? entry.balanceAfter().toPlainString() : "0.0000",
                            entry.description(),
                            entry.correlationId(),
                            entry.occurredAt() != null ? entry.occurredAt().toString() : null
                    ))
                    .toList();
        } catch (HttpClientErrorException.NotFound ex) {
            return List.of();
        }
    }

    @SuppressWarnings("unused")
    public AccountView getAccountFallback(UUID accountId, Throwable cause) {
        log.warn("Circuit breaker fallback for account-query-service balance {}: {}", accountId, cause.getMessage());
        return AccountView.degraded(accountId.toString());
    }

    @SuppressWarnings("unused")
    public List<StatementEntryView> getStatementEntriesFallback(UUID accountId, Throwable cause) {
        log.warn("Circuit breaker fallback for account-query-service statement {}: {}", accountId, cause.getMessage());
        return List.of();
    }

    private record AccountBalancePayload(
            UUID accountId,
            String accountNumber,
            String ownerName,
            String currency,
            BigDecimal balance,
            String status,
            long ledgerVersion,
            Instant updatedAt,
            boolean stale,
            String dataFreshness,
            String source
    ) {
    }

    private record AccountStatementPayload(List<StatementEntryPayload> entries) {
    }

    private record StatementEntryPayload(
            UUID id,
            UUID transferId,
            UUID counterpartyAccountId,
            String direction,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            String description,
            String correlationId,
            Instant occurredAt
    ) {
    }
}
