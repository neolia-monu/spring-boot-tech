package io.nexuspay.graphql.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.graphql.model.LedgerEntryView;
import io.nexuspay.graphql.model.TransferView;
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
public class LedgerClient {

    private static final Logger log = LoggerFactory.getLogger(LedgerClient.class);

    private final RestClient restClient;

    public LedgerClient(@Qualifier("ledgerRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @CircuitBreaker(name = "ledger", fallbackMethod = "getTransferFallback")
    public TransferView getTransfer(UUID transferId) {
        try {
            TransferPayload payload = restClient.get()
                    .uri("/api/v1/ledger/transfers/{id}", transferId)
                    .retrieve()
                    .body(TransferPayload.class);
            if (payload == null) {
                throw new IllegalStateException("Empty transfer response for transfer " + transferId);
            }
            List<LedgerEntryView> entries = payload.entries() == null
                    ? List.of()
                    : payload.entries().stream()
                    .map(entry -> new LedgerEntryView(
                            entry.id().toString(),
                            entry.accountId().toString(),
                            entry.entryType(),
                            entry.amount() != null ? entry.amount().toPlainString() : "0.0000",
                            entry.currency(),
                            entry.balanceAfter() != null ? entry.balanceAfter().toPlainString() : "0.0000",
                            entry.createdAt() != null ? entry.createdAt().toString() : null
                    ))
                    .toList();

            return new TransferView(
                    payload.transferId().toString(),
                    payload.sourceAccountId().toString(),
                    payload.destinationAccountId().toString(),
                    payload.amount() != null ? payload.amount().toPlainString() : "0.0000",
                    payload.currency(),
                    payload.description(),
                    payload.status(),
                    payload.idempotencyKey(),
                    payload.correlationId(),
                    payload.createdAt() != null ? payload.createdAt().toString() : null,
                    entries
            );
        } catch (HttpClientErrorException.NotFound ex) {
            return null;
        }
    }

    @SuppressWarnings("unused")
    public TransferView getTransferFallback(UUID transferId, Throwable cause) {
        log.warn("Circuit breaker fallback for ledger-service transfer {}: {}", transferId, cause.getMessage());
        return TransferView.degraded(transferId.toString());
    }

    private record TransferPayload(
            UUID transferId,
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            String description,
            String status,
            String idempotencyKey,
            String correlationId,
            Instant createdAt,
            List<LedgerEntryPayload> entries
    ) {
    }

    private record LedgerEntryPayload(
            UUID id,
            UUID accountId,
            String entryType,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            Instant createdAt
    ) {
    }
}
