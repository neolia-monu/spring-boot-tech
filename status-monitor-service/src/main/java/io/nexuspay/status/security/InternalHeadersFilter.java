package io.nexuspay.status.security;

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
public class InternalHeadersFilter extends OncePerRequestFilter {

    public static final String HEADER_ROBOTS_TAG = "X-Robots-Tag";
    public static final String VALUE_ROBOTS_TAG = "noindex, nofollow";
    public static final String HEADER_INTERNAL_SERVICE = "X-Internal-Service";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String correlationId = CorrelationHeaders.resolveOrGenerate(request.getHeader(CorrelationHeaders.CORRELATION_ID));
        response.setHeader(HEADER_ROBOTS_TAG, VALUE_ROBOTS_TAG);
        response.setHeader(HEADER_INTERNAL_SERVICE, "true");
        response.setHeader(CorrelationHeaders.CORRELATION_ID, correlationId);
        MDC.put("correlationId", correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove("correlationId");
        }
    }
}
