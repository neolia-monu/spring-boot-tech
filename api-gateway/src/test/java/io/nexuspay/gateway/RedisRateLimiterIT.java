package io.nexuspay.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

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
                "nexuspay.gateway.rate-limit.enabled=true",
                "nexuspay.gateway.rate-limit.replenish-rate=1",
                "nexuspay.gateway.rate-limit.burst-capacity=2",
                "nexuspay.gateway.rate-limit.requested-tokens=1"
        }
)
@Testcontainers
class RedisRateLimiterIT {

    private static final RSAKey TEST_RSA_KEY = generateRsaKey();
    private static final HttpServer LEDGER_SERVER = startLedgerServer();

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("nexuspay.gateway.routes.ledger-uri", () -> "http://127.0.0.1:" + LEDGER_SERVER.getAddress().getPort());
    }

    @AfterAll
    static void tearDown() {
        LEDGER_SERVER.stop(0);
    }

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUpClient() {
        this.webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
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
    void enforces429TooManyRequestsAgainstRealRedisWhenBurstExceeded() throws Exception {
        String aliceToken = signJwt("alice-rate-test");
        int okCount = 0;
        int rateLimitedCount = 0;

        for (int i = 0; i < 6; i++) {
            int status = webTestClient.get()
                    .uri("/api/v1/ledger/ping")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                    .exchange()
                    .returnResult(String.class)
                    .getStatus()
                    .value();
            if (status == 200) {
                okCount++;
            } else if (status == 429) {
                rateLimitedCount++;
            }
        }

        assertThat(okCount).isGreaterThanOrEqualTo(1);
        assertThat(rateLimitedCount).isGreaterThanOrEqualTo(1);

        // Separate subject gets its own Redis bucket
        String bobToken = signJwt("bob-rate-test");
        webTestClient.get()
                .uri("/api/v1/ledger/ping")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                .exchange()
                .expectStatus().isOk();
    }

    private static String signJwt(String subject) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("http://localhost:8081")
                .subject(subject)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("roles", List.of("ROLE_USER"))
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
                    .keyID("gw-redis-it-key")
                    .build();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static HttpServer startLedgerServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/ledger/ping", exchange -> {
                byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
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
