package io.nexuspay.status.api;

import io.nexuspay.status.model.ComponentHealth;
import io.nexuspay.status.model.HealthStatus;
import io.nexuspay.status.model.IncidentEntry;
import io.nexuspay.status.model.IncidentSeverity;
import io.nexuspay.status.model.PlatformStatus;
import io.nexuspay.status.model.PlatformSummary;
import io.nexuspay.status.model.ServiceStatusSnapshot;
import io.nexuspay.status.service.HealthStatusAggregator;
import io.nexuspay.status.service.ServiceHealthPoller;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.cloud.consul.enabled=false",
        "spring.cloud.consul.discovery.enabled=false",
        "management.otlp.tracing.export.enabled=false",
        "nexuspay.monitor.polling-enabled=false"
})
@AutoConfigureMockMvc
@WithMockUser(username = "ops", roles = "INTERNAL_OPS")
class InternalStatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HealthStatusAggregator aggregator;

    @MockitoBean
    private ServiceHealthPoller poller;

    private ServiceStatusSnapshot sampleSnapshot(String id, String tier, HealthStatus healthStatus) {
        return new ServiceStatusSnapshot(
                id,
                id,
                tier,
                "http://localhost:8081",
                "Core ledger",
                healthStatus,
                200,
                14,
                15.5,
                22,
                99.5,
                0,
                Instant.parse("2026-12-22T12:00:00Z"),
                Instant.parse("2026-12-22T11:00:00Z"),
                "OK",
                List.of(new ComponentHealth("db", HealthStatus.UP, Map.of("database", "PostgreSQL"))),
                List.of()
        );
    }

    @Test
    void returnsPlatformSummary() throws Exception {
        PlatformSummary summary = new PlatformSummary(
                PlatformStatus.OPERATIONAL, 10, 10, 0, 0, 0, 100.0, 18.4,
                Instant.parse("2026-12-22T12:00:00Z"), 0, 15,
                List.of("Edge", "Core Domain", "AI & Orchestration", "Platform Infra")
        );
        when(aggregator.getSummary()).thenReturn(summary);

        mockMvc.perform(get("/internal/api/v1/status/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("OPERATIONAL"))
                .andExpect(jsonPath("$.totalServices").value(10))
                .andExpect(jsonPath("$.upCount").value(10))
                .andExpect(jsonPath("$.degradedCount").value(0))
                .andExpect(jsonPath("$.downCount").value(0))
                .andExpect(jsonPath("$.uptimePercent").value(100.0));
    }

    @Test
    void returnsFilteredServicesList() throws Exception {
        when(aggregator.getServices("Core Domain", "UP", "ledger"))
                .thenReturn(List.of(sampleSnapshot("ledger-service", "Core Domain", HealthStatus.UP)));

        mockMvc.perform(get("/internal/api/v1/status/services")
                        .param("tier", "Core Domain")
                        .param("status", "UP")
                        .param("q", "ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("ledger-service"))
                .andExpect(jsonPath("$[0].tier").value("Core Domain"))
                .andExpect(jsonPath("$[0].status").value("UP"));
    }

    @Test
    void returnsSingleServiceWhenFoundAnd404WhenMissing() throws Exception {
        when(aggregator.getService("ledger-service"))
                .thenReturn(Optional.of(sampleSnapshot("ledger-service", "Core Domain", HealthStatus.UP)));
        when(aggregator.getService("does-not-exist"))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/internal/api/v1/status/services/ledger-service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("ledger-service"))
                .andExpect(jsonPath("$.components[0].name").value("db"));

        mockMvc.perform(get("/internal/api/v1/status/services/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.errorCode").value("resource-not-found"));
    }

    @Test
    void manualPollTriggersPollerAndReturnsUpdatedSummary() throws Exception {
        PlatformSummary updated = new PlatformSummary(
                PlatformStatus.PARTIAL_OUTAGE, 10, 9, 0, 1, 0, 90.0, 24.0,
                Instant.parse("2026-12-22T12:01:00Z"), 1, 15,
                List.of("Edge", "Core Domain", "AI & Orchestration", "Platform Infra")
        );
        when(poller.pollAll()).thenReturn(updated);

        mockMvc.perform(post("/internal/api/v1/status/poll"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("PARTIAL_OUTAGE"))
                .andExpect(jsonPath("$.downCount").value(1));

        verify(poller).pollAll();
    }

    @Test
    void returnsIncidentsTimeline() throws Exception {
        IncidentEntry incident = new IncidentEntry(
                "inc-1",
                "ledger-service",
                "Ledger Service",
                "Core Domain",
                HealthStatus.UP,
                HealthStatus.DOWN,
                IncidentSeverity.CRITICAL,
                Instant.parse("2026-12-22T12:00:30Z"),
                null,
                "HTTP 503"
        );
        when(aggregator.getIncidents(100)).thenReturn(List.of(incident));

        mockMvc.perform(get("/internal/api/v1/status/incidents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("inc-1"))
                .andExpect(jsonPath("$[0].previousStatus").value("UP"))
                .andExpect(jsonPath("$[0].newStatus").value("DOWN"))
                .andExpect(jsonPath("$[0].severity").value("CRITICAL"));
    }
}
