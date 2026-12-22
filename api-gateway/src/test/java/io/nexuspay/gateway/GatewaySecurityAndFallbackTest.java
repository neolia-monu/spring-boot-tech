package io.nexuspay.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.nexuspay.common.api.CorrelationHeaders;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.config.import=",
                "spring.cloud.config.enabled=false",
                "spring.cloud.consul.enabled=false",
                "spring.cloud.consul.discovery.enabled=false",
                "spring.cloud.vault.enabled=false",
                "management.otlp.tracing.export.enabled=false",
                "management.health.redis.enabled=false",
                "nexuspay.gateway.rate-limit.enabled=false"
        }
)
class GatewaySecurityAndFallbackTest {

    private static final RSAKey TEST_RSA_KEY = generateRsaKey();
    private static final HttpServer LEDGER_SERVER = startServer("/api/v1/ledger/ping", 200, "{\"service\":\"ledger\",\"ok\":true}");
    private static final HttpServer FAILING_ACCOUNTS_SERVER = startServer("/api/v1/accounts/down", 503, "boom");
    private static final HttpServer AUTH_SERVER = startServer("/api/v1/auth/token", 200, "{\"accessToken\":\"stub\"}");
    private static final AtomicReference<String> LAST_CORRELATION_ID = new AtomicReference<>();
    private static final AtomicReference<String> LAST_TRACEPARENT = new AtomicReference<>();
    private static final AtomicReference<String> LAST_API_VERSION = new AtomicReference<>();

    @DynamicPropertySource
    static void routeProperties(DynamicPropertyRegistry registry) {
        registry.add("nexuspay.gateway.routes.ledger-uri", () -> "http://127.0.0.1:" + LEDGER_SERVER.getAddress().getPort());
        registry.add("nexuspay.gateway.routes.accounts-uri", () -> "http://127.0.0.1:" + FAILING_ACCOUNTS_SERVER.getAddress().getPort());
        registry.add("nexuspay.gateway.routes.auth-uri", () -> "http://127.0.0.1:" + AUTH_SERVER.getAddress().getPort());
        registry.add("nexuspay.gateway.routes.settlements-uri", () -> "http://127.0.0.1:1");
    }

    @AfterAll
    static void tearDown() {
        LEDGER_SERVER.stop(0);
        FAILING_ACCOUNTS_SERVER.stop(0);
        AUTH_SERVER.stop(0);
    }

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void clearCapturedHeaders() {
        this.webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        LAST_CORRELATION_ID.set(null);
        LAST_TRACEPARENT.set(null);
        LAST_API_VERSION.set(null);
    }

    @TestConfiguration
    static class TestJwtDecoderConfig {
        @Bean
        @Primary
        ReactiveJwtDecoder testReactiveJwtDecoder() throws Exception {
            return NimbusReactiveJwtDecoder.withPublicKey(TEST_RSA_KEY.toRSAPublicKey()).build();
        }
    }

    @Test
    void protectedRouteReturns401Rfc7807WithoutToken() {
        webTestClient.get()
                .uri("/api/v1/ledger/ping")
                .header(CorrelationHeaders.CORRELATION_ID, "corr-unauth")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(CorrelationHeaders.CORRELATION_ID, "corr-unauth")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.errorCode").isEqualTo("unauthorized")
                .jsonPath("$.correlationId").isEqualTo("corr-unauth");
    }

    @Test
    void protectedRouteReturns401WithInvalidJwt() {
        webTestClient.get()
                .uri("/api/v1/ledger/ping")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-valid-jwt")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.errorCode").isEqualTo("unauthorized");
    }

    @Test
    void protectedRouteForwardsWithValidJwtAndPropagatesTracingHeaders() throws Exception {
        String token = signJwt("alice", List.of("ROLE_ADMIN"));
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

        webTestClient.get()
                .uri("/api/v1/ledger/ping")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(CorrelationHeaders.CORRELATION_ID, "corr-valid-1")
                .header(CorrelationHeaders.TRACEPARENT, traceparent)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(CorrelationHeaders.CORRELATION_ID, "corr-valid-1")
                .expectHeader().valueEquals("X-API-Version", "v1")
                .expectBody()
                .jsonPath("$.service").isEqualTo("ledger")
                .jsonPath("$.ok").isEqualTo(true);

        assertThat(LAST_CORRELATION_ID.get()).isEqualTo("corr-valid-1");
        assertThat(LAST_TRACEPARENT.get())
                .startsWith("00-4bf92f3577b34da6a3ce929d0e0e4736-")
                .endsWith("-01")
                .hasSize(55);
        assertThat(LAST_API_VERSION.get()).isEqualTo("v1");
    }

    @Test
    void publicEndpointsArePermittedWithoutJwt() {
        webTestClient.post()
                .uri("/api/v1/auth/token")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"username\":\"alice\",\"password\":\"pw\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accessToken").isEqualTo("stub");

        webTestClient.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void circuitBreakerFallbackReturnsRfc7807ServiceUnavailableWhenDownstreamFails() throws Exception {
        String token = signJwt("alice", List.of("ROLE_ADMIN"));

        webTestClient.get()
                .uri("/api/v1/accounts/down")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(CorrelationHeaders.CORRELATION_ID, "corr-cb-503")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.errorCode").isEqualTo("service-unavailable")
                .jsonPath("$.correlationId").isEqualTo("corr-cb-503");

        // Unreachable downstream triggers fallback as well
        webTestClient.get()
                .uri("/api/v1/settlements/batches")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectBody()
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.errorCode").isEqualTo("service-unavailable");
    }

    @Test
    void directFallbackEndpointsReturn503ProblemDetail() {
        for (String service : List.of("ledger", "accounts", "settlements", "auth")) {
            webTestClient.get()
                    .uri("/fallback/" + service)
                    .exchange()
                    .expectStatus().isEqualTo(503)
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(503)
                    .jsonPath("$.errorCode").isEqualTo("service-unavailable");
        }
    }

    private static String signJwt(String subject, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("http://localhost:8081")
                .subject(subject)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_RSA_KEY.getKeyID()).build(),
                claims
        );
        jwt.sign(new RSASSASigner(TEST_RSA_KEY.toRSAPrivateKey()));
        return jwt.serialize();
    }

    private static RSAKey generateRsaKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair kp = generator.generateKeyPair();
            return new RSAKey.Builder((RSAPublicKey) kp.getPublic())
                    .privateKey((RSAPrivateKey) kp.getPrivate())
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyID("gw-test-key")
                    .build();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static HttpServer startServer(String path, int status, String responseBody) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(path, exchange -> {
                LAST_CORRELATION_ID.set(exchange.getRequestHeaders().getFirst(CorrelationHeaders.CORRELATION_ID));
                LAST_TRACEPARENT.set(exchange.getRequestHeaders().getFirst(CorrelationHeaders.TRACEPARENT));
                LAST_API_VERSION.set(exchange.getRequestHeaders().getFirst("X-API-Version"));
                byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
