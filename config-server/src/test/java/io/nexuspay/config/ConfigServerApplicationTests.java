package io.nexuspay.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.cloud.config.server.native.search-locations=file:../config-repo,file:./config-repo",
                "spring.cloud.vault.enabled=false"
        }
)
@ActiveProfiles("native")
class ConfigServerApplicationTests {

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void actuatorHealthReportsUp() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/actuator/health"))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    void servesSharedAndServiceSpecificConfigFromNativeRepo() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/ledger-service/default"))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"name\":\"ledger-service\"")
                .contains("ledger-service.yml")
                .contains("application.yml")
                .contains("8081");
    }

    @Test
    void servesConfigForAllWave2Services() throws Exception {
        String[] services = {
                "auth-service",
                "api-gateway",
                "ledger-service",
                "account-query-service",
                "settlement-batch-service"
        };

        for (String service : services) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + port + "/" + service + "/default"))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode())
                    .as("Config endpoint status for %s", service)
                    .isEqualTo(200);
            assertThat(response.body())
                    .as("Config payload for %s", service)
                    .contains(service + ".yml");
        }
    }
}
