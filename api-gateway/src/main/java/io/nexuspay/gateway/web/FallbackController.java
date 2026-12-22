package io.nexuspay.gateway.web;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ApiProblemFactory;
import io.nexuspay.gateway.filter.CorrelationAndVersionGlobalFilter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import java.net.URI;

@RestController
@RequestMapping("/fallback")
public class FallbackController {

    @RequestMapping("/ledger")
    public ResponseEntity<ProblemDetail> ledgerFallback(ServerWebExchange exchange) {
        return unavailable("ledger-service", exchange);
    }

    @RequestMapping("/accounts")
    public ResponseEntity<ProblemDetail> accountsFallback(ServerWebExchange exchange) {
        return unavailable("account-query-service", exchange);
    }

    @RequestMapping("/settlements")
    public ResponseEntity<ProblemDetail> settlementsFallback(ServerWebExchange exchange) {
        return unavailable("settlement-batch-service", exchange);
    }

    @RequestMapping("/auth")
    public ResponseEntity<ProblemDetail> authFallback(ServerWebExchange exchange) {
        return unavailable("auth-service", exchange);
    }

    private static ResponseEntity<ProblemDetail> unavailable(String serviceName, ServerWebExchange exchange) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(
                exchange.getRequest().getHeaders().getFirst(CorrelationHeaders.CORRELATION_ID)
        );
        ProblemDetail problem = ApiProblemFactory.serviceUnavailable(
                serviceName + " is temporarily unavailable; please retry shortly",
                URI.create(exchange.getRequest().getPath().value()),
                correlationId
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .header(CorrelationAndVersionGlobalFilter.API_VERSION_HEADER, CorrelationAndVersionGlobalFilter.API_VERSION_VALUE)
                .body(problem);
    }
}
