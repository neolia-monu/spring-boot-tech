package io.nexuspay.gateway.filter;

import io.nexuspay.common.api.CorrelationHeaders;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class CorrelationAndVersionGlobalFilter implements GlobalFilter, Ordered {

    public static final String API_VERSION_HEADER = "X-API-Version";
    public static final String API_VERSION_VALUE = "v1";
    public static final String GATEWAY_SERVICE_HEADER = "X-Gateway-Service";
    public static final String GATEWAY_SERVICE_VALUE = "api-gateway";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String correlationId = CorrelationHeaders.resolveOrGenerate(
                request.getHeaders().getFirst(CorrelationHeaders.CORRELATION_ID)
        );

        ServerHttpRequest mutatedRequest = request.mutate()
                .headers(headers -> {
                    headers.set(CorrelationHeaders.CORRELATION_ID, correlationId);
                    headers.set(API_VERSION_HEADER, API_VERSION_VALUE);
                    headers.set(GATEWAY_SERVICE_HEADER, GATEWAY_SERVICE_VALUE);
                    propagateIfPresent(request, headers, CorrelationHeaders.TRACEPARENT);
                    propagateIfPresent(request, headers, CorrelationHeaders.TRACESTATE);
                    propagateIfPresent(request, headers, CorrelationHeaders.B3_SINGLE);
                    propagateIfPresent(request, headers, CorrelationHeaders.B3_TRACE_ID);
                    propagateIfPresent(request, headers, CorrelationHeaders.B3_SPAN_ID);
                    propagateIfPresent(request, headers, CorrelationHeaders.B3_SAMPLED);
                })
                .build();

        exchange.getResponse().getHeaders().set(CorrelationHeaders.CORRELATION_ID, correlationId);
        exchange.getResponse().getHeaders().set(API_VERSION_HEADER, API_VERSION_VALUE);

        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static void propagateIfPresent(
            ServerHttpRequest source,
            org.springframework.http.HttpHeaders target,
            String headerName
    ) {
        String value = source.getHeaders().getFirst(headerName);
        if (value != null && !value.isBlank()) {
            target.set(headerName, value);
        }
    }
}
