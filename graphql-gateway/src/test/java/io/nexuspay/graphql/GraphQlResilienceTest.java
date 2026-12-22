package io.nexuspay.graphql;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureGraphQlTester
@ActiveProfiles("test")
class GraphQlResilienceTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TRANSFER_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private static final HttpServer DOWNSTREAM_SERVER;
    private static final AtomicInteger ACCOUNT_STATUS = new AtomicInteger(200);
    private static final AtomicInteger LEDGER_STATUS = new AtomicInteger(500);
    private static final AtomicInteger SETTLEMENT_STATUS = new AtomicInteger(500);
    private static final AtomicInteger ACCOUNT_CALLS = new AtomicInteger(0);

    static {
        try {
            DOWNSTREAM_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            DOWNSTREAM_SERVER.createContext("/api/v1/accounts/", exchange -> {
                ACCOUNT_CALLS.incrementAndGet();
                int code = ACCOUNT_STATUS.get();
                String body;
                if (code == 200 && exchange.getRequestURI().getPath().endsWith("/balance")) {
                    body = """
                            {
                              "accountId": "%s",
                              "accountNumber": "ACC-RES-1",
                              "ownerName": "Alice",
                              "currency": "USD",
                              "balance": 999.0000,
                              "status": "ACTIVE",
                              "ledgerVersion": 2,
                              "updatedAt": "2026-12-22T10:00:00Z",
                              "stale": false,
                              "dataFreshness": "CACHE_HIT",
                              "source": "redis-cache"
                            }
                            """.formatted(ACCOUNT_ID);
                } else if (code == 200 && exchange.getRequestURI().getPath().endsWith("/statement")) {
                    body = """
                            {
                              "accountId": "%s",
                              "accountNumber": "ACC-RES-1",
                              "ownerName": "Alice",
                              "currency": "USD",
                              "balance": 999.0000,
                              "ledgerVersion": 2,
                              "stale": false,
                              "dataFreshness": "CACHE_HIT",
                              "source": "redis-cache",
                              "entries": []
                            }
                            """.formatted(ACCOUNT_ID);
                } else {
                    body = "{\"title\":\"Internal Server Error\",\"status\":500}";
                }
                sendJson(exchange, code, body);
            });
            DOWNSTREAM_SERVER.createContext("/api/v1/ledger/", exchange ->
                    sendJson(exchange, LEDGER_STATUS.get(), "{\"title\":\"Ledger Down\",\"status\":500}"));
            DOWNSTREAM_SERVER.createContext("/api/v1/settlements/", exchange ->
                    sendJson(exchange, SETTLEMENT_STATUS.get(), "{\"title\":\"Settlement Down\",\"status\":500}"));
            DOWNSTREAM_SERVER.start();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to start stub downstream server", e);
        }
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @DynamicPropertySource
    static void registerDownstreamUrls(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + DOWNSTREAM_SERVER.getAddress().getPort();
        registry.add("nexuspay.graphql.services.account-query-url", () -> baseUrl);
        registry.add("nexuspay.graphql.services.ledger-url", () -> baseUrl);
        registry.add("nexuspay.graphql.services.settlement-url", () -> baseUrl);
    }

    @AfterAll
    static void tearDown() {
        DOWNSTREAM_SERVER.stop(0);
    }

    @Autowired
    private GraphQlTester graphQlTester;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void resetState() {
        circuitBreakerRegistry.circuitBreaker("accountQuery").reset();
        circuitBreakerRegistry.circuitBreaker("ledger").reset();
        circuitBreakerRegistry.circuitBreaker("settlementBatch").reset();
        ACCOUNT_STATUS.set(200);
        LEDGER_STATUS.set(500);
        SETTLEMENT_STATUS.set(500);
        ACCOUNT_CALLS.set(0);
    }

    @Test
    void downstreamFailuresReturnPartialPlatformOverviewWithDegradedServices() {
        graphQlTester.document("""
                        query($accountId: ID!, $transferId: ID) {
                          platformOverview(accountId: $accountId, transferId: $transferId) {
                            serviceStatus
                            degradedServices
                            account { accountNumber dataFreshness }
                            transfer { id status }
                            settlementBatches { id }
                          }
                        }
                        """)
                .variable("accountId", ACCOUNT_ID.toString())
                .variable("transferId", TRANSFER_ID.toString())
                .execute()
                .path("platformOverview.serviceStatus").entity(String.class).isEqualTo("PARTIAL")
                .path("platformOverview.degradedServices").entityList(String.class)
                .satisfies(list -> assertThat(list).containsExactlyInAnyOrder("ledger-service", "settlement-batch-service"))
                .path("platformOverview.account.accountNumber").entity(String.class).isEqualTo("ACC-RES-1")
                .path("platformOverview.transfer.status").entity(String.class).isEqualTo("DEGRADED")
                .path("platformOverview.settlementBatches").entityList(Object.class).hasSize(0);
    }

    @Test
    void repeatedAccountQueryFailuresOpenCircuitBreakerAndShortCircuitToFallback() {
        ACCOUNT_STATUS.set(500);

        String query = """
                query($id: ID!) {
                  account(id: $id) {
                    id
                    status
                    stale
                    dataFreshness
                    source
                  }
                }
                """;

        // minimum-number-of-calls is 2 with 50% failure threshold -> opens CB on 2nd failure
        for (int i = 0; i < 2; i++) {
            graphQlTester.document(query)
                    .variable("id", ACCOUNT_ID.toString())
                    .execute()
                    .path("account.status").entity(String.class).isEqualTo("DEGRADED")
                    .path("account.stale").entity(Boolean.class).isEqualTo(true)
                    .path("account.dataFreshness").entity(String.class).isEqualTo("CIRCUIT_BREAKER_FALLBACK")
                    .path("account.source").entity(String.class).isEqualTo("circuit-breaker-fallback");
        }

        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("accountQuery");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        int callsAfterOpen = ACCOUNT_CALLS.get();
        graphQlTester.document(query)
                .variable("id", ACCOUNT_ID.toString())
                .execute()
                .path("account.dataFreshness").entity(String.class).isEqualTo("CIRCUIT_BREAKER_FALLBACK");

        assertThat(ACCOUNT_CALLS.get()).isEqualTo(callsAfterOpen);
    }
}
