package io.nexuspay.common.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiConstantsTest {

    @Test
    void apiVersionAndServicePathsUseV1Prefix() {
        assertThat(ApiConstants.API_V1_PREFIX).isEqualTo("/api/v1");
        assertThat(ApiConstants.LEDGER_PATH).isEqualTo("/api/v1/ledger");
        assertThat(ApiConstants.ACCOUNTS_PATH).isEqualTo("/api/v1/accounts");
        assertThat(ApiConstants.SETTLEMENTS_PATH).isEqualTo("/api/v1/settlements");
        assertThat(ApiConstants.AUTH_PATH).isEqualTo("/oauth2");
        assertThat(ApiConstants.PROBLEM_BASE_URI).startsWith("https://").endsWith("/");
    }

    @Test
    void correlationAndTracingHeaderNamesMatchStandards() {
        assertThat(CorrelationHeaders.IDEMPOTENCY_KEY).isEqualTo("X-Idempotency-Key");
        assertThat(CorrelationHeaders.CORRELATION_ID).isEqualTo("X-Correlation-Id");
        assertThat(CorrelationHeaders.TRACEPARENT).isEqualTo("traceparent");
        assertThat(CorrelationHeaders.TRACESTATE).isEqualTo("tracestate");
        assertThat(CorrelationHeaders.B3_SINGLE).isEqualTo("b3");
        assertThat(CorrelationHeaders.B3_TRACE_ID).isEqualTo("X-B3-TraceId");
        assertThat(CorrelationHeaders.B3_SPAN_ID).isEqualTo("X-B3-SpanId");
        assertThat(CorrelationHeaders.B3_SAMPLED).isEqualTo("X-B3-Sampled");
    }

    @Test
    void resolveOrGeneratePreservesIncomingOrGeneratesUuid() {
        assertThat(CorrelationHeaders.resolveOrGenerate("  corr-123  ")).isEqualTo("corr-123");
        String generated = CorrelationHeaders.resolveOrGenerate("   ");
        assertThat(generated).isNotBlank().hasSize(36);
        assertThat(CorrelationHeaders.resolveOrGenerate(null)).isNotBlank().hasSize(36);
    }
}
