package io.nexuspay.graphql.config;

import io.nexuspay.common.api.CorrelationHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String correlationId = CorrelationHeaders.resolveOrGenerate(request.getHeader(CorrelationHeaders.CORRELATION_ID));
        String traceParent = request.getHeader(CorrelationHeaders.TRACEPARENT);
        MDC.put("correlationId", correlationId);
        if (traceParent != null && !traceParent.isBlank()) {
            MDC.put("traceparent", traceParent);
        }
        response.setHeader(CorrelationHeaders.CORRELATION_ID, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove("correlationId");
            MDC.remove("traceparent");
        }
    }
}
