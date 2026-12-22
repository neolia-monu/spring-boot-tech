package io.nexuspay.auth;

import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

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
                "nexuspay.security.issuer-uri=http://localhost:8081",
                "nexuspay.security.jwt-kid=openldap-it-key"
        }
)
@Testcontainers
class AuthServiceOpenLdapIT {

    private static final String BOOTSTRAP_LDIF = loadUnixLdif(
            Path.of("../docker/openldap/bootstrap.ldif").toAbsolutePath().normalize()
    );

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> OPENLDAP = new GenericContainer<>("osixia/openldap:1.5.0")
            .withEnv("LDAP_ORGANISATION", "NexusPay")
            .withEnv("LDAP_DOMAIN", "nexuspay.io")
            .withEnv("LDAP_ADMIN_PASSWORD", "admin")
            .withExposedPorts(389)
            .withCopyToContainer(
                    Transferable.of(BOOTSTRAP_LDIF.getBytes(StandardCharsets.UTF_8), 0644),
                    "/container/service/slapd/assets/config/bootstrap/ldif/custom/50-bootstrap.ldif"
            )
            .withCommand("--copy-service")
            .waitingFor(Wait.forLogMessage(".*slapd starting.*\\n", 1)
                    .withStartupTimeout(Duration.ofSeconds(60)));

    private static String loadUnixLdif(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read bootstrap LDIF at " + path, ex);
        }
    }

    @DynamicPropertySource
    static void ldapProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.ldap.urls", () -> "ldap://" + OPENLDAP.getHost() + ":" + OPENLDAP.getMappedPort(389));
        registry.add("spring.ldap.base", () -> "dc=nexuspay,dc=io");
        registry.add("spring.ldap.username", () -> "cn=admin,dc=nexuspay,dc=io");
        registry.add("spring.ldap.password", () -> "admin");
    }

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void authenticatesAliceAgainstRealOpenLdapAndVerifiesJwtViaJwks() throws Exception {
        HttpResponse<String> tokenResponse = postToken("alice", "alice-dev-password");
        assertThat(tokenResponse.statusCode()).isEqualTo(200);

        JsonNode tokenJson = objectMapper.readTree(tokenResponse.body());
        String accessToken = tokenJson.get("accessToken").asString();
        assertThat(tokenJson.get("roles").toString()).contains("ROLE_ADMIN", "ROLE_TRADER");

        // Verify signature strictly from /.well-known/jwks.json
        HttpResponse<String> jwksResponse = httpClient.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl() + "/.well-known/jwks.json")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(jwksResponse.statusCode()).isEqualTo(200);

        JWKSet jwkSet = JWKSet.parse(jwksResponse.body());
        RSAKey publicKey = (RSAKey) jwkSet.getKeyByKeyId("openldap-it-key");
        assertThat(publicKey).isNotNull();

        SignedJWT signedJwt = SignedJWT.parse(accessToken);
        JWSVerifier verifier = new RSASSAVerifier(publicKey.toRSAPublicKey());
        assertThat(signedJwt.verify(verifier)).isTrue();
        assertThat(signedJwt.getJWTClaimsSet().getSubject()).isEqualTo("alice");

        // Verify /api/v1/auth/me with issued Bearer token
        HttpResponse<String> meResponse = httpClient.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl() + "/api/v1/auth/me"))
                        .header("Authorization", "Bearer " + accessToken)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(meResponse.statusCode()).isEqualTo(200);
        assertThat(meResponse.body()).contains("\"username\":\"alice\"").contains("ROLE_ADMIN");
    }

    @Test
    void authenticatesBobWithUserRoleOnly() throws Exception {
        HttpResponse<String> tokenResponse = postToken("bob", "bob-dev-password");
        assertThat(tokenResponse.statusCode()).isEqualTo(200);

        JsonNode tokenJson = objectMapper.readTree(tokenResponse.body());
        assertThat(tokenJson.get("roles").toString())
                .contains("ROLE_USER")
                .doesNotContain("ROLE_ADMIN");
    }

    @Test
    void rejectsWrongPasswordAndUnknownUser() throws Exception {
        HttpResponse<String> wrongPassword = postToken("alice", "not-her-password");
        assertThat(wrongPassword.statusCode()).isEqualTo(401);
        assertThat(wrongPassword.body()).contains("unauthorized");

        HttpResponse<String> unknownUser = postToken("charlie", "whatever");
        assertThat(unknownUser.statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> postToken(String username, String password) throws Exception {
        String body = """
                {
                  "grantType": "password",
                  "username": "%s",
                  "password": "%s"
                }
                """.formatted(username, password);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + "/api/v1/auth/token"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }
}
