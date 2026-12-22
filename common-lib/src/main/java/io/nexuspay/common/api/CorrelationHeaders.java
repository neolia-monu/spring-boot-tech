package io.nexuspay.common.api;

import java.util.UUID;

public final class CorrelationHeaders {

    public static final String IDEMPOTENCY_KEY = "X-Idempotency-Key";
    public static final String CORRELATION_ID = "X-Correlation-Id";
    public static final String TRACEPARENT = "traceparent";
    public static final String TRACESTATE = "tracestate";
    public static final String B3_SINGLE = "b3";
    public static final String B3_TRACE_ID = "X-B3-TraceId";
    public static final String B3_SPAN_ID = "X-B3-SpanId";
    public static final String B3_SAMPLED = "X-B3-Sampled";

    private CorrelationHeaders() {
    }

    public static String resolveOrGenerate(String incoming) {
        if (incoming == null || incoming.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return incoming.trim();
    }
}
