package io.nexuspay.ledger.grpc;

import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.nexuspay.common.api.CorrelationHeaders;
import org.slf4j.MDC;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

/**
 * Extracts {@code X-Correlation-Id} and W3C {@code traceparent} from incoming gRPC metadata
 * into SLF4J MDC for the lifetime of each RPC callback, echoes {@code X-Correlation-Id} back
 * in response headers, and restores MDC cleanly afterwards.
 */
@Component
@GlobalServerInterceptor
public class GrpcCorrelationServerInterceptor implements ServerInterceptor {

    static final Metadata.Key<String> CORRELATION_ID_KEY =
            Metadata.Key.of(CorrelationHeaders.CORRELATION_ID, Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> TRACEPARENT_KEY =
            Metadata.Key.of(CorrelationHeaders.TRACEPARENT, Metadata.ASCII_STRING_MARSHALLER);

    private static final String MDC_CORRELATION_ID = "correlationId";
    private static final String MDC_TRACEPARENT = "traceparent";

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next
    ) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(headers.get(CORRELATION_ID_KEY));
        String traceParent = normalize(headers.get(TRACEPARENT_KEY));

        ServerCall<ReqT, RespT> headerEchoingCall = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void sendHeaders(Metadata responseHeaders) {
                responseHeaders.put(CORRELATION_ID_KEY, correlationId);
                super.sendHeaders(responseHeaders);
            }
        };

        ServerCall.Listener<ReqT> delegate = callWithMdc(
                correlationId, traceParent, () -> next.startCall(headerEchoingCall, headers));

        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onMessage(ReqT message) {
                runWithMdc(correlationId, traceParent, () -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                runWithMdc(correlationId, traceParent, super::onHalfClose);
            }

            @Override
            public void onCancel() {
                runWithMdc(correlationId, traceParent, super::onCancel);
            }

            @Override
            public void onComplete() {
                runWithMdc(correlationId, traceParent, super::onComplete);
            }

            @Override
            public void onReady() {
                runWithMdc(correlationId, traceParent, super::onReady);
            }
        };
    }

    private static void runWithMdc(String correlationId, String traceParent, Runnable action) {
        callWithMdc(correlationId, traceParent, () -> {
            action.run();
            return null;
        });
    }

    private static <T> T callWithMdc(String correlationId, String traceParent, java.util.function.Supplier<T> action) {
        String previousCorrelationId = MDC.get(MDC_CORRELATION_ID);
        String previousTraceParent = MDC.get(MDC_TRACEPARENT);
        MDC.put(MDC_CORRELATION_ID, correlationId);
        if (traceParent != null) {
            MDC.put(MDC_TRACEPARENT, traceParent);
        } else {
            MDC.remove(MDC_TRACEPARENT);
        }
        try {
            return action.get();
        } finally {
            restore(MDC_CORRELATION_ID, previousCorrelationId);
            restore(MDC_TRACEPARENT, previousTraceParent);
        }
    }

    private static void restore(String key, String previousValue) {
        if (previousValue != null) {
            MDC.put(key, previousValue);
        } else {
            MDC.remove(key);
        }
    }

    private static String normalize(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
