package io.nexuspay.query.client;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.query.api.dto.LedgerAccountSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

@Component
public class LedgerAuthoritativeClient {

    private final RestClient restClient;

    public LedgerAuthoritativeClient(
            RestClient.Builder loadBalancedRestClientBuilder,
            @Value("${nexuspay.account-query.ledger-service-url:http://ledger-service}") String ledgerServiceUrl
    ) {
        this.restClient = loadBalancedRestClientBuilder
                .baseUrl(ledgerServiceUrl)
                .build();
    }

    public LedgerAccountSnapshot fetchAccount(UUID accountId, String correlationId, String traceParent) {
        RestClient.RequestHeadersSpec<?> spec = restClient.get()
                .uri("/api/v1/ledger/accounts/{id}", accountId);
        if (correlationId != null && !correlationId.isBlank()) {
            spec = spec.header(CorrelationHeaders.CORRELATION_ID, correlationId);
        }
        if (traceParent != null && !traceParent.isBlank()) {
            spec = spec.header(CorrelationHeaders.TRACEPARENT, traceParent);
        }
        LedgerAccountSnapshot snapshot = spec.retrieve().body(LedgerAccountSnapshot.class);
        if (snapshot == null) {
            throw new IllegalStateException("Empty authoritative response from ledger-service for account " + accountId);
        }
        return snapshot;
    }
}
