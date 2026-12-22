package io.nexuspay.status.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.nexuspay.status.config.MonitorProperties;
import io.nexuspay.status.model.ComponentHealth;
import io.nexuspay.status.model.HealthStatus;
import io.nexuspay.status.model.IncidentEntry;
import io.nexuspay.status.model.IncidentSeverity;
import io.nexuspay.status.model.PlatformStatus;
import io.nexuspay.status.model.PlatformSummary;
import io.nexuspay.status.model.ProbeResult;
import io.nexuspay.status.model.ServiceStatusSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class HealthStatusAggregatorTest {

    private MonitorProperties props(List<MonitorProperties.TargetConfig> targets, int historySize, int maxIncidents) {
        MonitorProperties properties = new MonitorProperties();
        properties.setPollingEnabled(false);
        properties.setPollInterval(Duration.ofSeconds(15));
        properties.setRequestTimeout(Duration.ofSeconds(2));
        properties.setHistorySize(historySize);
        properties.setMaxIncidents(maxIncidents);
        properties.setTargets(targets);
        return properties;
    }

    private List<MonitorProperties.TargetConfig> fourTargets() {
        return List.of(
                new MonitorProperties.TargetConfig("api-gateway", "API Gateway", "Edge", "http://localhost:8080", "Edge gateway"),
                new MonitorProperties.TargetConfig("ledger-service", "Ledger Service", "Core Domain", "http://localhost:8081", "Core ledger"),
                new MonitorProperties.TargetConfig("fraud-scoring-service", "Fraud Scoring", "AI & Orchestration", "http://localhost:8085", "AI fraud"),
                new MonitorProperties.TargetConfig("config-server", "Config Server", "Platform Infra", "http://localhost:8888", "Config")
        );
    }

    private ProbeResult probe(String id, String tier, HealthStatus status, int httpCode, long latencyMs, Instant at, String msg) {
        return new ProbeResult(
                id,
                id,
                tier,
                "http://localhost:8080",
                status,
                httpCode,
                latencyMs,
                at,
                msg,
                List.of(new ComponentHealth("db", status, Map.of("database", "PostgreSQL")))
        );
    }

    @Test
    void computesExactCountsAndOverallStatusTransitions() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HealthStatusAggregator aggregator = new HealthStatusAggregator(props(fourTargets(), 60, 200), registry);
        Instant t0 = Instant.parse("2026-12-22T12:00:00Z");

        // Initial state: all UNKNOWN -> DEGRADED overall (no DOWN, but unknownCount > 0)
        PlatformSummary initial = aggregator.getSummary();
        assertThat(initial.totalServices()).isEqualTo(4);
        assertThat(initial.unknownCount()).isEqualTo(4);
        assertThat(initial.upCount()).isZero();
        assertThat(initial.overallStatus()).isEqualTo(PlatformStatus.DEGRADED);

        // All UP -> OPERATIONAL
        aggregator.recordBatch(List.of(
                probe("api-gateway", "Edge", HealthStatus.UP, 200, 12, t0, "OK"),
                probe("ledger-service", "Core Domain", HealthStatus.UP, 200, 18, t0, "OK"),
                probe("fraud-scoring-service", "AI & Orchestration", HealthStatus.UP, 200, 25, t0, "OK"),
                probe("config-server", "Platform Infra", HealthStatus.UP, 200, 8, t0, "OK")
        ));
        PlatformSummary operational = aggregator.getSummary();
        assertThat(operational.overallStatus()).isEqualTo(PlatformStatus.OPERATIONAL);
        assertThat(operational.upCount()).isEqualTo(4);
        assertThat(operational.degradedCount()).isZero();
        assertThat(operational.downCount()).isZero();
        assertThat(operational.unknownCount()).isZero();
        assertThat(operational.uptimePercent()).isEqualTo(100.0);

        // 1 DEGRADED, 3 UP -> DEGRADED
        Instant t1 = t0.plusSeconds(15);
        aggregator.record(probe("fraud-scoring-service", "AI & Orchestration", HealthStatus.DEGRADED, 200, 140, t1, "OUT_OF_SERVICE"));
        PlatformSummary degraded = aggregator.getSummary();
        assertThat(degraded.overallStatus()).isEqualTo(PlatformStatus.DEGRADED);
        assertThat(degraded.upCount()).isEqualTo(3);
        assertThat(degraded.degradedCount()).isEqualTo(1);
        assertThat(degraded.downCount()).isZero();

        // 1 DOWN, 1 DEGRADED, 2 UP -> PARTIAL_OUTAGE
        Instant t2 = t1.plusSeconds(15);
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.DOWN, 503, 210, t2, "HTTP 503"));
        PlatformSummary partial = aggregator.getSummary();
        assertThat(partial.overallStatus()).isEqualTo(PlatformStatus.PARTIAL_OUTAGE);
        assertThat(partial.downCount()).isEqualTo(1);
        assertThat(partial.degradedCount()).isEqualTo(1);
        assertThat(partial.upCount()).isEqualTo(2);

        // 2 DOWN out of 4 (>= 50%) -> MAJOR_OUTAGE
        Instant t3 = t2.plusSeconds(15);
        aggregator.record(probe("api-gateway", "Edge", HealthStatus.DOWN, 0, 2000, t3, "Timeout after 2000ms"));
        PlatformSummary major = aggregator.getSummary();
        assertThat(major.overallStatus()).isEqualTo(PlatformStatus.MAJOR_OUTAGE);
        assertThat(major.downCount()).isEqualTo(2);
    }

    @Test
    void calculatesAvgAndP95LatencyAndCapsHeartbeatHistoryAt60Ticks() {
        HealthStatusAggregator aggregator = new HealthStatusAggregator(
                props(List.of(fourTargets().getFirst()), 60, 200),
                new SimpleMeterRegistry()
        );
        Instant base = Instant.parse("2026-12-22T12:00:00Z");

        // Record 80 ticks: latencies 1..80 -> last 60 kept are 21..80
        for (int i = 1; i <= 80; i++) {
            aggregator.record(probe("api-gateway", "Edge", HealthStatus.UP, 200, i, base.plusSeconds(i * 10L), "OK"));
        }

        ServiceStatusSnapshot snapshot = aggregator.getService("api-gateway").orElseThrow();
        assertThat(snapshot.history()).hasSize(60);
        assertThat(snapshot.lastLatencyMs()).isEqualTo(80);
        // Mean of 21..80 = (21 + 80) / 2.0 = 50.5
        assertThat(snapshot.avgLatencyMs()).isCloseTo(50.5, within(0.01));
        // Nearest-rank p95 of 60 elements (21..80): ceil(0.95 * 60) = 57th element -> 20 + 57 = 77
        assertThat(snapshot.p95LatencyMs()).isEqualTo(77);
        assertThat(snapshot.uptimePercent()).isEqualTo(100.0);
        assertThat(snapshot.consecutiveFailures()).isZero();
    }

    @Test
    void tracksStateTransitionIncidentsDurationAndCapsRingBuffer() {
        HealthStatusAggregator aggregator = new HealthStatusAggregator(
                props(List.of(fourTargets().get(1)), 60, 3),
                new SimpleMeterRegistry()
        );
        Instant t0 = Instant.parse("2026-12-22T12:00:00Z");

        // Initial UNKNOWN -> UP should not emit noisy incident
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.UP, 200, 10, t0, "OK"));
        assertThat(aggregator.getIncidents(10)).isEmpty();

        // UP -> DOWN (CRITICAL)
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.DOWN, 503, 50, t0.plusSeconds(15), "DB unreachable"));
        assertThat(aggregator.getService("ledger-service").orElseThrow().consecutiveFailures()).isEqualTo(1);

        // Same state DOWN -> DOWN should not emit duplicate incident, only increment consecutiveFailures
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.DOWN, 503, 60, t0.plusSeconds(30), "DB unreachable"));
        assertThat(aggregator.getService("ledger-service").orElseThrow().consecutiveFailures()).isEqualTo(2);
        assertThat(aggregator.getIncidents(10)).hasSize(1);

        // DOWN -> UP (INFO, duration 45s)
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.UP, 200, 12, t0.plusSeconds(60), "Recovered"));
        assertThat(aggregator.getService("ledger-service").orElseThrow().consecutiveFailures()).isZero();
        List<IncidentEntry> incidents = aggregator.getIncidents(10);
        assertThat(incidents).hasSize(2);
        assertThat(incidents.getFirst().previousStatus()).isEqualTo(HealthStatus.DOWN);
        assertThat(incidents.getFirst().newStatus()).isEqualTo(HealthStatus.UP);
        assertThat(incidents.getFirst().severity()).isEqualTo(IncidentSeverity.INFO);
        assertThat(incidents.getFirst().durationSeconds()).isEqualTo(45L);
        assertThat(incidents.get(1).severity()).isEqualTo(IncidentSeverity.CRITICAL);

        // Trigger two more transitions to verify maxIncidents=3 cap
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.DEGRADED, 200, 100, t0.plusSeconds(75), "Slow"));
        aggregator.record(probe("ledger-service", "Core Domain", HealthStatus.UP, 200, 15, t0.plusSeconds(90), "Normal"));
        List<IncidentEntry> capped = aggregator.getIncidents(10);
        assertThat(capped).hasSize(3);
        assertThat(capped.getFirst().previousStatus()).isEqualTo(HealthStatus.DEGRADED);
        assertThat(capped.getFirst().newStatus()).isEqualTo(HealthStatus.UP);
    }

    @Test
    void filtersServicesByTierStatusAndQuery() {
        HealthStatusAggregator aggregator = new HealthStatusAggregator(props(fourTargets(), 60, 200), new SimpleMeterRegistry());
        Instant t0 = Instant.parse("2026-12-22T12:00:00Z");

        aggregator.recordBatch(List.of(
                probe("api-gateway", "Edge", HealthStatus.UP, 200, 10, t0, "OK"),
                probe("ledger-service", "Core Domain", HealthStatus.DOWN, 503, 90, t0, "Down"),
                probe("fraud-scoring-service", "AI & Orchestration", HealthStatus.DEGRADED, 200, 50, t0, "Warn"),
                probe("config-server", "Platform Infra", HealthStatus.UP, 200, 7, t0, "OK")
        ));

        assertThat(aggregator.getServices("Core Domain", null, null))
                .extracting(ServiceStatusSnapshot::id)
                .containsExactly("ledger-service");
        assertThat(aggregator.getServices(null, "UP", null))
                .extracting(ServiceStatusSnapshot::id)
                .containsExactlyInAnyOrder("api-gateway", "config-server");
        assertThat(aggregator.getServices(null, null, "fraud"))
                .extracting(ServiceStatusSnapshot::id)
                .containsExactly("fraud-scoring-service");
    }

    @Test
    void registersExpectedPrometheusGauges() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HealthStatusAggregator aggregator = new HealthStatusAggregator(props(fourTargets(), 60, 200), registry);
        Instant t0 = Instant.parse("2026-12-22T12:00:00Z");

        aggregator.recordBatch(List.of(
                probe("api-gateway", "Edge", HealthStatus.UP, 200, 11, t0, "OK"),
                probe("ledger-service", "Core Domain", HealthStatus.DOWN, 503, 95, t0, "Down"),
                probe("fraud-scoring-service", "AI & Orchestration", HealthStatus.DEGRADED, 200, 44, t0, "Warn"),
                probe("config-server", "Platform Infra", HealthStatus.UP, 200, 6, t0, "OK")
        ));

        assertThat(registry.get("nexuspay_platform_services_total").gauge().value()).isEqualTo(4.0);
        assertThat(registry.get("nexuspay_platform_services_up").gauge().value()).isEqualTo(2.0);
        assertThat(registry.get("nexuspay_platform_services_degraded").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("nexuspay_platform_services_down").gauge().value()).isEqualTo(1.0);

        assertThat(registry.get("nexuspay_service_up").tags("service", "api-gateway", "tier", "Edge").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("nexuspay_service_up").tags("service", "fraud-scoring-service", "tier", "AI & Orchestration").gauge().value()).isEqualTo(0.5);
        assertThat(registry.get("nexuspay_service_up").tags("service", "ledger-service", "tier", "Core Domain").gauge().value()).isEqualTo(0.0);
        assertThat(registry.get("nexuspay_service_health_latency_ms").tags("service", "ledger-service", "tier", "Core Domain").gauge().value()).isEqualTo(95.0);
    }
}
