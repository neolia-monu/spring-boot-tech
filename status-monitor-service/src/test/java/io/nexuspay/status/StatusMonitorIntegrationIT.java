package io.nexuspay.status;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.cloud.consul.enabled=false",
        "spring.cloud.consul.discovery.enabled=false",
        "management.otlp.tracing.export.enabled=false",
        "nexuspay.monitor.polling-enabled=false",
        "nexuspay.monitor.request-timeout=350ms",
        "nexuspay.monitor.security.api-key=it-monitor-key"
})
@AutoConfigureMockMvc
class StatusMonitorIntegrationIT {

    private static HttpServer upServer;
    private static HttpServer degradedServer;
    private static HttpServer flakyServer;
    private static HttpServer slowServer;

    private static final AtomicInteger FLAKY_CODE = new AtomicInteger(503);
    private static final AtomicReference<String> FLAKY_BODY = new AtomicReference<>("""
            {
              "status": "DOWN",
              "components": {
                "db": { "status": "DOWN", "details": { "error": "connection refused" } }
              }
            }
            """);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerTargets(DynamicPropertyRegistry registry) throws IOException {
        upServer = startServer((exchange) -> {
            String json = """
                    {
                      "status": "UP",
                      "components": {
                        "db": { "status": "UP", "details": { "database": "PostgreSQL" } },
                        "redis": { "status": "UP" },
                        "diskSpace": { "status": "UP" }
                      }
                    }
                    """;
            sendJson(exchange, 200, json);
        });

        degradedServer = startServer((exchange) -> {
            String json = """
                    {
                      "status": "OUT_OF_SERVICE",
                      "components": {
                        "kafka": { "status": "UP" },
                        "circuitBreakers": { "status": "OUT_OF_SERVICE" }
                      }
                    }
                    """;
            sendJson(exchange, 200, json);
        });

        flakyServer = startServer((exchange) -> sendJson(exchange, FLAKY_CODE.get(), FLAKY_BODY.get()));

        slowServer = startServer((exchange) -> {
            try {
                Thread.sleep(1200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            sendJson(exchange, 200, "{\"status\":\"UP\"}");
        });

        registry.add("nexuspay.monitor.targets[0].id", () -> "api-gateway");
        registry.add("nexuspay.monitor.targets[0].name", () -> "API Gateway");
        registry.add("nexuspay.monitor.targets[0].tier", () -> "Edge");
        registry.add("nexuspay.monitor.targets[0].url", () -> baseUrl(upServer));

        registry.add("nexuspay.monitor.targets[1].id", () -> "fraud-scoring-service");
        registry.add("nexuspay.monitor.targets[1].name", () -> "Fraud Scoring");
        registry.add("nexuspay.monitor.targets[1].tier", () -> "AI & Orchestration");
        registry.add("nexuspay.monitor.targets[1].url", () -> baseUrl(degradedServer));

        registry.add("nexuspay.monitor.targets[2].id", () -> "ledger-service");
        registry.add("nexuspay.monitor.targets[2].name", () -> "Ledger Service");
        registry.add("nexuspay.monitor.targets[2].tier", () -> "Core Domain");
        registry.add("nexuspay.monitor.targets[2].url", () -> baseUrl(flakyServer));

        registry.add("nexuspay.monitor.targets[3].id", () -> "settlement-batch-service");
        registry.add("nexuspay.monitor.targets[3].name", () -> "Settlement Batch");
        registry.add("nexuspay.monitor.targets[3].tier", () -> "Core Domain");
        registry.add("nexuspay.monitor.targets[3].url", () -> baseUrl(slowServer));
    }

    @AfterAll
    static void stopServers() {
        stopQuietly(upServer);
        stopQuietly(degradedServer);
        stopQuietly(flakyServer);
        stopQuietly(slowServer);
    }

    @Test
    void pollsTargetsConcurrentlyTracksIncidentRecoveryAndExposesPrometheusGauges() throws Exception {
        // First poll: 1 UP, 1 DEGRADED, 1 DOWN (503), 1 DOWN (timeout) -> MAJOR_OUTAGE
        String poll1Json = mockMvc.perform(post("/internal/api/v1/status/poll")
                        .header("X-Internal-Monitor-Key", "it-monitor-key"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode poll1 = objectMapper.readTree(poll1Json);

        assertThat(poll1.get("totalServices").asInt()).isEqualTo(4);
        assertThat(poll1.get("upCount").asInt()).isEqualTo(1);
        assertThat(poll1.get("degradedCount").asInt()).isEqualTo(1);
        assertThat(poll1.get("downCount").asInt()).isEqualTo(2);
        assertThat(poll1.get("unknownCount").asInt()).isZero();
        assertThat(poll1.get("overallStatus").asString()).isEqualTo("MAJOR_OUTAGE");

        // Verify sub-components parsed for UP target
        String apiGwJson = mockMvc.perform(get("/internal/api/v1/status/services/api-gateway")
                        .header("X-Internal-Monitor-Key", "it-monitor-key"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode apiGw = objectMapper.readTree(apiGwJson);
        assertThat(apiGw.get("status").asString()).isEqualTo("UP");
        assertThat(apiGw.get("components").size()).isEqualTo(3);

        // Verify flaky service recovers -> PARTIAL_OUTAGE and recovery incident is recorded
        FLAKY_CODE.set(200);
        FLAKY_BODY.set("""
                {
                  "status": "UP",
                  "components": {
                    "db": { "status": "UP" }
                  }
                }
                """);

        String poll2Json = mockMvc.perform(post("/internal/api/v1/status/poll")
                        .header("X-Internal-Monitor-Key", "it-monitor-key"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode poll2 = objectMapper.readTree(poll2Json);

        assertThat(poll2.get("upCount").asInt()).isEqualTo(2);
        assertThat(poll2.get("degradedCount").asInt()).isEqualTo(1);
        assertThat(poll2.get("downCount").asInt()).isEqualTo(1);
        assertThat(poll2.get("overallStatus").asString()).isEqualTo("PARTIAL_OUTAGE");

        // Verify recovery incident logged for ledger-service (DOWN -> UP)
        String incidentsJson = mockMvc.perform(get("/internal/api/v1/status/incidents")
                        .header("X-Internal-Monitor-Key", "it-monitor-key"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode incidents = objectMapper.readTree(incidentsJson);
        boolean foundRecovery = false;
        for (JsonNode entry : incidents) {
            if ("ledger-service".equals(entry.get("serviceId").asString())
                    && "DOWN".equals(entry.get("previousStatus").asString())
                    && "UP".equals(entry.get("newStatus").asString())) {
                foundRecovery = true;
                break;
            }
        }
        assertThat(foundRecovery).isTrue();

        // Verify custom Prometheus gauges exposed
        String prometheus = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(prometheus)
                // Micrometer registers nexuspay_platform_services_total; Prometheus 1.x OpenMetrics strips _total from GAUGEs
                .contains("nexuspay_platform_services{")
                .contains("nexuspay_platform_services_up")
                .contains("nexuspay_platform_services_degraded")
                .contains("nexuspay_platform_services_down")
                .contains("nexuspay_service_up{")
                .contains("nexuspay_service_health_latency_ms{");
    }

    private static HttpServer startServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/actuator/health", handler);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        return server;
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void stopQuietly(HttpServer server) {
        if (server != null) {
            server.stop(0);
        }
    }
}
