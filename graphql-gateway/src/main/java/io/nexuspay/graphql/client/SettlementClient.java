package io.nexuspay.graphql.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.nexuspay.graphql.model.SettlementBatchView;
import io.nexuspay.graphql.model.SettlementQueryResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Component
public class SettlementClient {

    private static final Logger log = LoggerFactory.getLogger(SettlementClient.class);
    private static final ParameterizedTypeReference<List<SettlementBatchPayload>> BATCH_LIST_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient restClient;

    public SettlementClient(@Qualifier("settlementRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @CircuitBreaker(name = "settlementBatch", fallbackMethod = "listBatchesFallback")
    public SettlementQueryResult listBatches(String settlementDate) {
        List<SettlementBatchPayload> payloads = restClient.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/api/v1/settlements/batches");
                    if (settlementDate != null && !settlementDate.isBlank()) {
                        uriBuilder.queryParam("settlementDate", settlementDate);
                    }
                    return uriBuilder.build();
                })
                .retrieve()
                .body(BATCH_LIST_TYPE);

        if (payloads == null) {
            return new SettlementQueryResult(List.of(), false);
        }

        List<SettlementBatchView> views = payloads.stream()
                .map(batch -> new SettlementBatchView(
                        batch.id().toString(),
                        batch.settlementDate() != null ? batch.settlementDate().toString() : "",
                        batch.jobExecutionId(),
                        batch.currency(),
                        batch.itemCount(),
                        batch.totalAmount() != null ? batch.totalAmount().toPlainString() : "0.0000",
                        batch.skippedCount(),
                        batch.status(),
                        batch.createdAt() != null ? batch.createdAt().toString() : null
                ))
                .toList();
        return new SettlementQueryResult(views, false);
    }

    @SuppressWarnings("unused")
    public SettlementQueryResult listBatchesFallback(String settlementDate, Throwable cause) {
        log.warn("Circuit breaker fallback for settlement-batch-service batches (date={}): {}",
                settlementDate, cause.getMessage());
        return new SettlementQueryResult(List.of(), true);
    }

    private record SettlementBatchPayload(
            UUID id,
            LocalDate settlementDate,
            long jobExecutionId,
            String currency,
            int itemCount,
            BigDecimal totalAmount,
            int skippedCount,
            String status,
            Instant createdAt
    ) {
    }
}
