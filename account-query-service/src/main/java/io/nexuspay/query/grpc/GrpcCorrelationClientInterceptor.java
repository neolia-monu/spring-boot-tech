package io.nexuspay.query.grpc;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.Context;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.nexuspay.common.api.CorrelationHeaders;
import org.slf4j.MDC;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.stereotype.Component;

/**
 * Propagates {@code X-Correlation-Id} and W3C {@code traceparent} onto outgoing gRPC metadata.
 * Reads explicit values from {@link Context} keys first, falling back to SLF4J {@link MDC}.
 */
@Component
@GlobalClientInterceptor
public class GrpcCorrelationClientInterceptor implements ClientInterceptor {

    public static final Context.Key<String> CORRELATION_ID_CTX = Context.key("nexuspay.correlationId");
    public static final Context.Key<String> TRACEPARENT_CTX = Context.key("nexuspay.traceparent");

    static final Metadata.Key<String> CORRELATION_ID_KEY =
            Metadata.Key.of(CorrelationHeaders.CORRELATION_ID, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> TRACEPARENT_KEY =
            Metadata.Key.of(CorrelationHeaders.TRACEPARENT, Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
            MethodDescriptor<ReqT, RespT> method,
            CallOptions callOptions,
            Channel next
    ) {
        return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, callOptions)) {
            @Override
            public void start(Listener<RespT> responseListener, Metadata headers) {
                String correlationId = firstNonBlank(CORRELATION_ID_CTX.get(), MDC.get("correlationId"));
                String traceParent = firstNonBlank(TRACEPARENT_CTX.get(), MDC.get("traceparent"));

                if (correlationId != null) {
                    headers.put(CORRELATION_ID_KEY, correlationId);
                }
                if (traceParent != null) {
                    headers.put(TRACEPARENT_KEY, traceParent);
                }
                super.start(responseListener, headers);
            }
        };
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }
}
