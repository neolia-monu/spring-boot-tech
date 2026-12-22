package io.nexuspay.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.vault.VaultContainer;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.profiles.active=native,vault",
                "spring.cloud.config.server.native.search-locations=file:./config-repo",
                "spring.cloud.vault.enabled=true",
                "spring.cloud.vault.authentication=TOKEN",
                "spring.cloud.vault.kv.enabled=true",
                "spring.cloud.vault.kv.backend=secret",
                "spring.cloud.vault.kv.application-name=config-server",
                "spring.config.import=vault://"
        }
)
class VaultConfigIntegrationIT {

    private static final String VAULT_TOKEN = "nexuspay-test-token";

    @Container
    static final VaultContainer<?> VAULT = new VaultContainer<>("hashicorp/vault:1.18")
            .withVaultToken(VAULT_TOKEN)
            .withSecretInVault("secret/config-server", "nexuspay.vault.test-secret=vault-verified-value");

    @DynamicPropertySource
    static void registerVaultProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.vault.host", VAULT::getHost);
        registry.add("spring.cloud.vault.port", () -> VAULT.getMappedPort(8200));
        registry.add("spring.cloud.vault.scheme", () -> "http");
        registry.add("spring.cloud.vault.token", () -> VAULT_TOKEN);
    }

    @Value("${nexuspay.vault.test-secret:missing}")
    private String vaultSecret;

    @Test
    void loadsKvV2SecretFromVaultContainer() {
        assertThat(VAULT.isRunning()).isTrue();
        assertThat(vaultSecret).isEqualTo("vault-verified-value");
    }
}
