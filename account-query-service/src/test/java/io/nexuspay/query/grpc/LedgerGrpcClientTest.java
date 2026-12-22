package io.nexuspay.query.grpc;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerAspect;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerConfigurationProperties;
import io.github.resilience4j.spring6.fallback.DefaultFallbackDecorator;
import io.github.resilience4j.spring6.fallback.FallbackDecorators;
import io.github.resilience4j.spring6.fallback.FallbackExecutor;
import io.github.resilience4j.spring6.spelresolver.DefaultSpelResolver;
import io.github.resilience4j.spring6.spelresolver.SpelResolver;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.StandardReflectionParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsRequest;
import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsResponse;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceRequest;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceResponse;
import io.nexuspay.grpc.ledger.v1.LedgerGrpcServiceGrpc;
import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.cache.AccountCacheService;
import io.nexuspay.query.domain.AccountProjectionEntity;
import io.nexuspay.query.repository.AccountProjectionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerGrpcClientTest {

    private static final Metadata.Key<String> CORRELATION_ID_KEY =
            Metadata.Key.of(CorrelationHeaders.CORRELATION_ID, Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> TRACEPARENT_KEY =
            Metadata.Key.of(CorrelationHeaders.TRACEPARENT, Metadata.ASCII_STRING_MARSHALLER);

    @Mock
    private AccountCacheService accountCacheService;

    @Mock
    private AccountProjectionRepository accountProjectionRepository;

    private Server server;
    private ManagedChannel channel;
    private LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub;
    private final AtomicReference<String> receivedCorrelationId = new AtomicReference<>();
    private final AtomicReference<String> receivedTraceParent = new AtomicReference<>();
    private final AtomicBoolean failWithUnavailable = new AtomicBoolean(false);

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        LedgerGrpcServiceGrpc.LedgerGrpcServiceImplBase fakeServer = new LedgerGrpcServiceGrpc.LedgerGrpcServiceImplBase() {
            @Override
            public void getAccountBalance(
                    GetAccountBalanceRequest request,
                    StreamObserver<GetAccountBalanceResponse> responseObserver
            ) {
                if (failWithUnavailable.get()) {
                    responseObserver.onError(Status.UNAVAILABLE
                            .withDescription("Simulated ledger outage")
                            .asRuntimeException());
                    return;
                }
                responseObserver.onNext(GetAccountBalanceResponse.newBuilder()
                        .setAccountId(request.getAccountId())
                        .setAccountNumber("ACC-GRPC-99")
                        .setOwnerName("Alice")
                        .setCurrency("USD")
                        .setBalance("750.2500")
                        .setStatus("ACTIVE")
                        .setVersion(9L)
                        .setUpdatedAt("2026-12-22T12:00:00Z")
                        .build());
                responseObserver.onCompleted();
            }

            @Override
            public void checkSufficientFunds(
                    CheckSufficientFundsRequest request,
                    StreamObserver<CheckSufficientFundsResponse> responseObserver
            ) {
                if (failWithUnavailable.get()) {
                    responseObserver.onError(Status.UNAVAILABLE
                            .withDescription("Simulated ledger outage")
                            .asRuntimeException());
                    return;
                }
                responseObserver.onNext(CheckSufficientFundsResponse.newBuilder()
                        .setAccountId(request.getAccountId())
                        .setSufficient(new BigDecimal("750.2500").compareTo(new BigDecimal(request.getAmount())) >= 0)
                        .setAvailableBalance("750.2500")
                        .setRequestedAmount(request.getAmount())
                        .setCurrency(request.getCurrency())
                        .build());
                responseObserver.onCompleted();
            }
        };

        ServerInterceptor headerCaptor = new ServerInterceptor() {
            @Override
            public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
                    ServerCall<ReqT, RespT> call,
                    Metadata headers,
                    ServerCallHandler<ReqT, RespT> next
            ) {
                receivedCorrelationId.set(headers.get(CORRELATION_ID_KEY));
                receivedTraceParent.set(headers.get(TRACEPARENT_KEY));
                return next.startCall(call, headers);
            }
        };

        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(ServerInterceptors.intercept(fakeServer, headerCaptor))
                .build()
                .start();

        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .intercept(new GrpcCorrelationClientInterceptor())
                .build();

        stub = LedgerGrpcServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() throws Exception {
        MDC.clear();
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        if (server != null) {
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void fetchAccountBalanceCallsStubAndPropagatesExplicitCorrelationMetadata() {
        UUID accountId = UUID.randomUUID();
        String corrId = "corr-client-001";
        String traceParent = "00-11111111111111111111111111111111-2222222222222222-01";
        LedgerGrpcClient client = new LedgerGrpcClient(stub, accountCacheService, accountProjectionRepository);

        AccountBalanceResponse response = client.fetchAccountBalance(accountId, corrId, traceParent);

        assertThat(response.accountId()).isEqualTo(accountId);
        assertThat(response.accountNumber()).isEqualTo("ACC-GRPC-99");
        assertThat(response.balance()).isEqualByComparingTo("750.2500");
        assertThat(response.stale()).isFalse();
        assertThat(response.dataFreshness()).isEqualTo("AUTHORITATIVE_CP");
        assertThat(response.source()).isEqualTo("ledger-service-grpc");
        assertThat(receivedCorrelationId.get()).isEqualTo(corrId);
        assertThat(receivedTraceParent.get()).isEqualTo(traceParent);
    }

    @Test
    void clientInterceptorFallsBackToMdcWhenExplicitValuesAreMissing() {
        UUID accountId = UUID.randomUUID();
        MDC.put("correlationId", "corr-from-mdc");
        MDC.put("traceparent", "00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-01");
        LedgerGrpcClient client = new LedgerGrpcClient(stub, accountCacheService, accountProjectionRepository);

        client.fetchAccountBalance(accountId, null, null);

        assertThat(receivedCorrelationId.get()).isEqualTo("corr-from-mdc");
        assertThat(receivedTraceParent.get()).isEqualTo("00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-01");
    }

    @Test
    void circuitBreakerFallsBackToRedisCacheOnStatusRuntimeException() {
        UUID accountId = UUID.randomUUID();
        failWithUnavailable.set(true);

        AccountBalanceResponse cached = new AccountBalanceResponse(
                accountId, "ACC-STALE-1", "Alice", "USD",
                new BigDecimal("600.0000"), "ACTIVE", 5L, Instant.now(),
                false, "CACHE_HIT", "redis-cache"
        );
        when(accountCacheService.getBalance(accountId)).thenReturn(Optional.of(cached));

        try (AnnotationConfigApplicationContext ctx = createResilientContext()) {
            LedgerGrpcClient proxied = ctx.getBean(LedgerGrpcClient.class);

            AccountBalanceResponse fallback = proxied.fetchAccountBalance(accountId, "corr-cb-1", null);

            assertThat(fallback.stale()).isTrue();
            assertThat(fallback.dataFreshness()).isEqualTo("STALE_PROJECTION_FALLBACK");
            assertThat(fallback.source()).isEqualTo("redis-cache-stale");
            assertThat(fallback.balance()).isEqualByComparingTo("600.0000");
        }
    }

    @Test
    void circuitBreakerFallsBackToReplicaProjectionWhenCacheMisses() {
        UUID accountId = UUID.randomUUID();
        failWithUnavailable.set(true);

        AccountProjectionEntity projection = AccountProjectionEntity.create(
                accountId, "ACC-DB-1", "Bob", "USD",
                new BigDecimal("410.0000"), "ACTIVE", 2L, UUID.randomUUID(), Instant.now()
        );
        when(accountCacheService.getBalance(accountId)).thenReturn(Optional.empty());
        when(accountProjectionRepository.findById(accountId)).thenReturn(Optional.of(projection));

        try (AnnotationConfigApplicationContext ctx = createResilientContext()) {
            LedgerGrpcClient proxied = ctx.getBean(LedgerGrpcClient.class);

            AccountBalanceResponse fallback = proxied.fetchAccountBalance(accountId, "corr-cb-2", null);

            assertThat(fallback.stale()).isTrue();
            assertThat(fallback.dataFreshness()).isEqualTo("STALE_PROJECTION_FALLBACK");
            assertThat(fallback.source()).isEqualTo("postgres-replica-stale");
            assertThat(fallback.balance()).isEqualByComparingTo("410.0000");
        }
    }

    @Test
    void checkSufficientFundsReturnsServerDecision() {
        UUID accountId = UUID.randomUUID();
        LedgerGrpcClient client = new LedgerGrpcClient(stub, accountCacheService, accountProjectionRepository);

        assertThat(client.checkSufficientFunds(accountId, new BigDecimal("500.0000"), "USD", "corr-1", null))
                .isTrue();
        assertThat(client.checkSufficientFunds(accountId, new BigDecimal("900.0000"), "USD", "corr-2", null))
                .isFalse();
    }

    private AnnotationConfigApplicationContext createResilientContext() {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean(LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub.class, () -> stub);
        ctx.registerBean(AccountCacheService.class, () -> accountCacheService);
        ctx.registerBean(AccountProjectionRepository.class, () -> accountProjectionRepository);
        ctx.register(ResilienceTestConfig.class);
        ctx.refresh();
        return ctx;
    }

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class ResilienceTestConfig {
        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                    .slidingWindowSize(4)
                    .minimumNumberOfCalls(2)
                    .failureRateThreshold(50f)
                    .build());
        }

        @Bean
        SpelResolver spelResolver(BeanFactory beanFactory) {
            return new DefaultSpelResolver(
                    new SpelExpressionParser(),
                    new StandardReflectionParameterNameDiscoverer(),
                    beanFactory
            );
        }

        @Bean
        FallbackExecutor fallbackExecutor(SpelResolver spelResolver) {
            return new FallbackExecutor(spelResolver, new FallbackDecorators(List.of(new DefaultFallbackDecorator())));
        }

        @Bean
        CircuitBreakerAspect circuitBreakerAspect(
                CircuitBreakerRegistry registry,
                FallbackExecutor fallbackExecutor,
                SpelResolver spelResolver
        ) {
            CircuitBreakerConfigurationProperties props = new CircuitBreakerConfigurationProperties();
            return new CircuitBreakerAspect(props, registry, List.of(), fallbackExecutor, spelResolver);
        }

        @Bean
        LedgerGrpcClient ledgerGrpcClient(
                LedgerGrpcServiceGrpc.LedgerGrpcServiceBlockingStub stub,
                AccountCacheService cacheService,
                AccountProjectionRepository projectionRepository
        ) {
            return new LedgerGrpcClient(stub, cacheService, projectionRepository);
        }
    }
}
