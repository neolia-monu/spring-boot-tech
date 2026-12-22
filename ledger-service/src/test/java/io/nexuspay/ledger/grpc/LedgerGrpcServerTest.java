package io.nexuspay.ledger.grpc;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.ForwardingClientCallListener;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsRequest;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsResponse;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceRequest;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceResponse;
import io.nexuspay.grpc.ledger.v1.GetTransferStatusRequest;
import io.nexuspay.grpc.ledger.v1.GetTransferStatusResponse;
import io.nexuspay.grpc.ledger.v1.LedgerGrpcServiceGrpc;
import io.nexuspay.ledger.api.dto.AccountResponse;
import io.nexuspay.ledger.api.dto.TransferResponse;
import io.nexuspay.ledger.service.LedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerGrpcServerTest {

    private static final Metadata.Key<String> CORRELATION_ID_KEY =
            Metadata.Key.of(CorrelationHeaders.CORRELATION_ID, Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> TRACEPARENT_KEY =
            Metadata.Key.of(CorrelationHeaders.TRACEPARENT, Metadata.ASCII_STRING_MARSHALLER);

    @Mock
    private LedgerService ledgerService;

    private Server server;
    private ManagedChannel channel;
    private final AtomicReference<String> capturedCorrelationMdc = new AtomicReference<>();
    private final AtomicReference<String> capturedTraceParentMdc = new AtomicReference<>();
    private final AtomicReference<String> capturedResponseCorrelationHeader = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        LedgerGrpcServerService grpcService = new LedgerGrpcServerService(ledgerService);
        GrpcCorrelationServerInterceptor interceptor = new GrpcCorrelationServerInterceptor();

        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(ServerInterceptors.intercept(grpcService, interceptor))
                .build()
                .start();

        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        if (server != null) {
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        MDC.clear();
    }

    @Test
    void getAccountBalanceReturnsMappedResponseAndPropagatesCorrelationMetadataToMdc() {
        UUID accountId = UUID.randomUUID();
        Instant updatedAt = Instant.parse("2026-12-22T12:00:00Z");
        when(ledgerService.getAccount(accountId)).thenAnswer(inv -> {
            capturedCorrelationMdc.set(MDC.get("correlationId"));
            capturedTraceParentMdc.set(MDC.get("traceparent"));
            return new AccountResponse(
                    accountId, "ACC-GRPC-1", "Alice", "USD",
                    new BigDecimal("1250.5000"), "ACTIVE", 7L, updatedAt, updatedAt
            );
        });

        String correlationId = "corr-grpc-123";
        String traceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc
                .newBlockingStub(channel)
                .withInterceptors(metadataClientInterceptor(correlationId, traceParent));

        GetAccountBalanceResponse response = stub.getAccountBalance(
                GetAccountBalanceRequest.newBuilder().setAccountId(accountId.toString()).build()
        );

        assertThat(response.getAccountId()).isEqualTo(accountId.toString());
        assertThat(response.getAccountNumber()).isEqualTo("ACC-GRPC-1");
        assertThat(response.getOwnerName()).isEqualTo("Alice");
        assertThat(response.getCurrency()).isEqualTo("USD");
        assertThat(response.getBalance()).isEqualTo("1250.5000");
        assertThat(response.getStatus()).isEqualTo("ACTIVE");
        assertThat(response.getVersion()).isEqualTo(7L);
        assertThat(response.getUpdatedAt()).isEqualTo("2026-12-22T12:00:00Z");

        assertThat(capturedCorrelationMdc.get()).isEqualTo(correlationId);
        assertThat(capturedTraceParentMdc.get()).isEqualTo(traceParent);
        assertThat(capturedResponseCorrelationHeader.get()).isEqualTo(correlationId);
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("traceparent")).isNull();
    }

    @Test
    void getAccountBalanceGeneratesCorrelationIdWhenHeaderMissing() {
        UUID accountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-22T12:05:00Z");
        when(ledgerService.getAccount(accountId)).thenAnswer(inv -> {
            capturedCorrelationMdc.set(MDC.get("correlationId"));
            return new AccountResponse(
                    accountId, "ACC-GRPC-GEN", "Bob", "USD",
                    new BigDecimal("100.0000"), "ACTIVE", 1L, now, now
            );
        });

        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc
                .newBlockingStub(channel)
                .withInterceptors(metadataClientInterceptor(null, null));

        stub.getAccountBalance(GetAccountBalanceRequest.newBuilder().setAccountId(accountId.toString()).build());

        assertThat(capturedCorrelationMdc.get()).isNotBlank();
        assertThat(capturedResponseCorrelationHeader.get()).isEqualTo(capturedCorrelationMdc.get());
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void getAccountBalanceMapsResourceNotFoundToNotFoundStatus() {
        UUID missingId = UUID.randomUUID();
        when(ledgerService.getAccount(missingId))
                .thenThrow(new ResourceNotFoundException("Account not found: " + missingId));

        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc.newBlockingStub(channel);

        assertThatThrownBy(() -> stub.getAccountBalance(
                GetAccountBalanceRequest.newBuilder().setAccountId(missingId.toString()).build()))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> {
                    StatusRuntimeException sre = (StatusRuntimeException) ex;
                    assertThat(sre.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
                    assertThat(sre.getStatus().getDescription()).contains(missingId.toString());
                });
    }

    @Test
    void getAccountBalanceMapsInvalidUuidToInvalidArgumentStatus() {
        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc.newBlockingStub(channel);

        assertThatThrownBy(() -> stub.getAccountBalance(
                GetAccountBalanceRequest.newBuilder().setAccountId("not-a-uuid").build()))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> assertThat(((StatusRuntimeException) ex).getStatus().getCode())
                        .isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    void getTransferStatusReturnsMappedResponseAndHandlesNotFound() {
        UUID transferId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID destId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-22T12:10:00Z");

        when(ledgerService.getTransfer(transferId)).thenReturn(new TransferResponse(
                transferId, sourceId, destId, new BigDecimal("42.7500"), "USD",
                "Invoice", "POSTED", "idem-1", "corr-1", createdAt, List.of()
        ));

        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc.newBlockingStub(channel);
        GetTransferStatusResponse response = stub.getTransferStatus(
                GetTransferStatusRequest.newBuilder().setTransferId(transferId.toString()).build()
        );

        assertThat(response.getTransferId()).isEqualTo(transferId.toString());
        assertThat(response.getSourceAccountId()).isEqualTo(sourceId.toString());
        assertThat(response.getDestinationAccountId()).isEqualTo(destId.toString());
        assertThat(response.getAmount()).isEqualTo("42.7500");
        assertThat(response.getCurrency()).isEqualTo("USD");
        assertThat(response.getStatus()).isEqualTo("POSTED");
        assertThat(response.getIdempotencyKey()).isEqualTo("idem-1");
        assertThat(response.getCorrelationId()).isEqualTo("corr-1");
        assertThat(response.getCreatedAt()).isEqualTo("2026-12-22T12:10:00Z");

        UUID missingTransferId = UUID.randomUUID();
        when(ledgerService.getTransfer(missingTransferId))
                .thenThrow(new ResourceNotFoundException("Transfer not found: " + missingTransferId));

        assertThatThrownBy(() -> stub.getTransferStatus(
                GetTransferStatusRequest.newBuilder().setTransferId(missingTransferId.toString()).build()))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> assertThat(((StatusRuntimeException) ex).getStatus().getCode())
                        .isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void checkSufficientFundsEvaluatesBalanceAndRejectsCurrencyMismatch() {
        UUID accountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-22T12:15:00Z");
        when(ledgerService.getAccount(accountId)).thenReturn(new AccountResponse(
                accountId, "ACC-FUNDS", "Carol", "USD",
                new BigDecimal("250.0000"), "ACTIVE", 3L, now, now
        ));

        LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub = LedgerGrpcServiceGrpc.newBlockingStub(channel);

        CheckSufficientFundsResponse sufficient = stub.checkSufficientFunds(
                CheckSufficientFundsRequest.newBuilder()
                        .setAccountId(accountId.toString())
                        .setAmount("250.0000")
                        .setCurrency("USD")
                        .build()
        );
        assertThat(sufficient.getSufficient()).isTrue();
        assertThat(sufficient.getAvailableBalance()).isEqualTo("250.0000");

        CheckSufficientFundsResponse insufficient = stub.checkSufficientFunds(
                CheckSufficientFundsRequest.newBuilder()
                        .setAccountId(accountId.toString())
                        .setAmount("250.0001")
                        .setCurrency("USD")
                        .build()
        );
        assertThat(insufficient.getSufficient()).isFalse();

        assertThatThrownBy(() -> stub.checkSufficientFunds(
                CheckSufficientFundsRequest.newBuilder()
                        .setAccountId(accountId.toString())
                        .setAmount("10.0000")
                        .setCurrency("EUR")
                        .build()))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> assertThat(((StatusRuntimeException) ex).getStatus().getCode())
                        .isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    private ClientInterceptor metadataClientInterceptor(String correlationId, String traceParent) {
        return new ClientInterceptor() {
            @Override
            public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
                    MethodDescriptor<ReqT, RespT> method,
                    CallOptions callOptions,
                    Channel next
            ) {
                return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, callOptions)) {
                    @Override
                    public void start(Listener<RespT> responseListener, Metadata headers) {
                        if (correlationId != null) {
                            headers.put(CORRELATION_ID_KEY, correlationId);
                        }
                        if (traceParent != null) {
                            headers.put(TRACEPARENT_KEY, traceParent);
                        }
                        Listener<RespT> capturingListener = new ForwardingClientCallListener.SimpleForwardingClientCallListener<>(responseListener) {
                            @Override
                            public void onHeaders(Metadata responseHeaders) {
                                capturedResponseCorrelationHeader.set(responseHeaders.get(CORRELATION_ID_KEY));
                                super.onHeaders(responseHeaders);
                            }
                        };
                        super.start(capturingListener, headers);
                    }
                };
            }
        };
    }
}
