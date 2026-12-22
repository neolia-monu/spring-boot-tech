package io.nexuspay.gateway.filter;

import io.nexuspay.common.api.CorrelationHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationAndVersionFilterTest {

    private final CorrelationAndVersionGlobalFilter filter = new CorrelationAndVersionGlobalFilter();

    @Test
    void generatesCorrelationIdAndSetsApiVersionWhenMissing() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ledger/accounts").build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        HttpHeaders downstreamHeaders = forwarded.get().getRequest().getHeaders();
        String correlationId = downstreamHeaders.getFirst(CorrelationHeaders.CORRELATION_ID);
        assertThat(correlationId).isNotBlank();
        assertThat(downstreamHeaders.getFirst("X-API-Version")).isEqualTo("v1");
        assertThat(downstreamHeaders.getFirst("X-Gateway-Service")).isEqualTo("api-gateway");

        HttpHeaders responseHeaders = exchange.getResponse().getHeaders();
        assertThat(responseHeaders.getFirst(CorrelationHeaders.CORRELATION_ID)).isEqualTo(correlationId);
        assertThat(responseHeaders.getFirst("X-API-Version")).isEqualTo("v1");
    }

    @Test
    void preservesIncomingCorrelationIdW3cAndB3TraceHeaders() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/ledger/transfers")
                        .header(CorrelationHeaders.CORRELATION_ID, "corr-12345")
                        .header(CorrelationHeaders.TRACEPARENT, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                        .header(CorrelationHeaders.TRACESTATE, "vendor=nexuspay")
                        .header(CorrelationHeaders.B3_TRACE_ID, "4bf92f3577b34da6a3ce929d0e0e4736")
                        .header(CorrelationHeaders.B3_SPAN_ID, "00f067aa0ba902b7")
                        .header(CorrelationHeaders.B3_SAMPLED, "1")
                        .build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwarded.get().getRequest().getHeaders();
        assertThat(headers.getFirst(CorrelationHeaders.CORRELATION_ID)).isEqualTo("corr-12345");
        assertThat(headers.getFirst(CorrelationHeaders.TRACEPARENT))
                .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(headers.getFirst(CorrelationHeaders.TRACESTATE)).isEqualTo("vendor=nexuspay");
        assertThat(headers.getFirst(CorrelationHeaders.B3_TRACE_ID)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(headers.getFirst(CorrelationHeaders.B3_SPAN_ID)).isEqualTo("00f067aa0ba902b7");
        assertThat(headers.getFirst(CorrelationHeaders.B3_SAMPLED)).isEqualTo("1");
        assertThat(headers.getFirst("X-API-Version")).isEqualTo("v1");
    }
}
