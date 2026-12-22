package io.nexuspay.settlement;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.nexuspay.settlement.service.ClearingHouseClient;
import io.nexuspay.settlement.service.ClearingHouseResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "chaos.monkey.enabled=true",
                "chaos.monkey.watcher.service=true",
                "chaos.monkey.watcher.controller=false",
                "chaos.monkey.watcher.rest-controller=false",
                "chaos.monkey.watcher.repository=false",
                "chaos.monkey.watcher.component=false",
                "chaos.monkey.assaults.level=1",
                "chaos.monkey.assaults.exceptions-active=false",
                "chaos.monkey.assaults.latency-active=false",
                "chaos.monkey.assaults.watched-custom-services[0]=io.nexuspay.settlement.service.ClearingHouseGateway",
                "resilience4j.circuitbreaker.instances.clearingHouse.sliding-window-size=4",
                "resilience4j.circuitbreaker.instances.clearingHouse.minimum-number-of-calls=4",
                "resilience4j.circuitbreaker.instances.clearingHouse.failure-rate-threshold=50",
                "resilience4j.circuitbreaker.instances.clearingHouse.wait-duration-in-open-state=30s",
                "resilience4j.circuitbreaker.instances.clearingHouse.register-health-indicator=true"
        }
)
@ActiveProfiles("chaos-monkey")
@Testcontainers(disabledWithoutDocker = false)
class ChaosResilienceIntegrationIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort
    private int port;

    @Autowired
    private ClearingHouseClient clearingHouseClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    void chaosMonkeyExceptionAssaultTriggersFallbackAndOpensCircuitBreaker() {
        RestClient restClient = RestClient.create("http://localhost:" + port);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("clearingHouse");
        circuitBreaker.reset();

        // 1. Actuator exposes Chaos Monkey status endpoint under chaos-monkey profile
        ResponseEntity<String> statusResponse = restClient.get()
                .uri("/actuator/chaosmonkey/status")
                .retrieve()
                .toEntity(String.class);
        assertThat(statusResponse.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 2. Baseline call succeeds when exception assault is inactive
        ClearingHouseResponse baseline = clearingHouseClient.submit("REF-BASELINE", new BigDecimal("100.00"), "USD");
        assertThat(baseline.accepted()).isTrue();
        assertThat(baseline.status()).isEqualTo("CLEARED");
        assertThat(baseline.fallbackUsed()).isFalse();

        // 3. Dynamically enable Chaos Monkey exception assault via Actuator HTTP endpoint
        Map<String, Object> assaultPayload = Map.of(
                "level", 1,
                "exceptionsActive", true,
                "latencyActive", false,
                "killApplicationActive", false,
                "watchedCustomServices", new String[]{"io.nexuspay.settlement.service.ClearingHouseGateway"}
        );
        ResponseEntity<String> assaultUpdate = restClient.post()
                .uri("/actuator/chaosmonkey/assaults")
                .contentType(MediaType.APPLICATION_JSON)
                .body(assaultPayload)
                .retrieve()
                .toEntity(String.class);
        assertThat(assaultUpdate.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 4. Invoke collaborator repeatedly — Chaos Monkey throws, Circuit Breaker catches & falls back
        int fallbackCount = 0;
        for (int i = 0; i < 6; i++) {
            ClearingHouseResponse response = clearingHouseClient.submit(
                    "REF-CHAOS-" + i, new BigDecimal("50.00"), "USD");
            if (response.fallbackUsed()) {
                fallbackCount++;
                assertThat(response.status()).isEqualTo("QUEUED_FALLBACK");
            }
        }

        // 5. Prove Chaos Monkey actually injected exceptions AND Circuit Breaker opened
        assertThat(fallbackCount).isGreaterThanOrEqualTo(4);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isGreaterThanOrEqualTo(2);

        // 6. Health & Prometheus expose circuit breaker observability
        String health = restClient.get()
                .uri("/actuator/health")
                .retrieve()
                .body(String.class);
        assertThat(health).contains("clearingHouse");

        String prometheus = restClient.get()
                .uri("/actuator/prometheus")
                .retrieve()
                .body(String.class);
        assertThat(prometheus).contains("resilience4j_circuitbreaker_state");

        // 7. Clean up assault toggle
        restClient.post()
                .uri("/actuator/chaosmonkey/disable")
                .retrieve()
                .toBodilessEntity();
    }
}
