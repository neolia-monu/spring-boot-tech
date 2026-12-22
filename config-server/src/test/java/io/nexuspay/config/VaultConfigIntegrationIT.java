package io.nexuspay.config;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.vault.VaultContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.cloud.config.server.native.search-locations=file:../config-repo,file:./config-repo",
                "spring.cloud.vault.kv.backend-version=2"
        }
)
@ActiveProfiles({"native", "vault"})
class VaultConfigIntegrationIT {

    private static final String VAULT_TOKEN = "nexuspay-test-token";

    @SuppressWarnings("resource")
    static final VaultContainer<?> VAULT = new VaultContainer<>("hashicorp/vault:1.18")
            .withVaultToken(VAULT_TOKEN)
            .withSecretInVault("secret/config-server", "nexuspay.vault.test-secret=vault-verified-value");

    static {
        VAULT.start();
        System.setProperty("VAULT_HOST", VAULT.getHost());
        System.setProperty("VAULT_PORT", String.valueOf(VAULT.getMappedPort(8200)));
        System.setProperty("VAULT_SCHEME", "http");
        System.setProperty("VAULT_ADDR", VAULT.getHttpHostAddress());
        System.setProperty("VAULT_TOKEN", VAULT_TOKEN);
    }

    @AfterAll
    static void tearDown() {
        System.clearProperty("VAULT_HOST");
        System.clearProperty("VAULT_PORT");
        System.clearProperty("VAULT_SCHEME");
        System.clearProperty("VAULT_ADDR");
        System.clearProperty("VAULT_TOKEN");
        VAULT.stop();
    }

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void configServerServesKvV2SecretFromVaultContainer() throws Exception {
        assertThat(VAULT.isRunning()).isTrue();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/config-server/default"))
                .header("X-Config-Token", VAULT_TOKEN)
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("vault:config-server")
                .contains("vault-verified-value");
    }
}
