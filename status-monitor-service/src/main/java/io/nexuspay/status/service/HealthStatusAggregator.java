package io.nexuspay.status.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.nexuspay.status.config.MonitorProperties;
import io.nexuspay.status.model.ComponentHealth;
import io.nexuspay.status.model.HealthStatus;
import io.nexuspay.status.model.HeartbeatTick;
import io.nexuspay.status.model.IncidentEntry;
import io.nexuspay.status.model.IncidentSeverity;
import io.nexuspay.status.model.PlatformStatus;
import io.nexuspay.status.model.PlatformSummary;
import io.nexuspay.status.model.ProbeResult;
import io.nexuspay.status.model.ServiceStatusSnapshot;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service("nexuspayHealthStatusAggregator")
public class HealthStatusAggregator {

    private final MonitorProperties properties;
    private final MeterRegistry meterRegistry;
    private final Map<String, ServiceState> states = new LinkedHashMap<>();
    private final Deque<IncidentEntry> incidents = new ArrayDeque<>();
    private Instant lastPolledAt;

    public HealthStatusAggregator(MonitorProperties properties, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.meterRegistry = meterRegistry;

        for (MonitorProperties.TargetConfig target : properties.getTargets()) {
            ServiceState state = new ServiceState(target);
            states.put(target.getId(), state);
            registerServiceGauges(state);
        }

        Gauge.builder("nexuspay_platform_services_total", this, agg -> agg.getSummary().totalServices())
                .description("Total number of monitored NexusPay services")
                .register(meterRegistry);
        Gauge.builder("nexuspay_platform_services_up", this, agg -> agg.getSummary().upCount())
                .description("Number of monitored NexusPay services currently UP")
                .register(meterRegistry);
        Gauge.builder("nexuspay_platform_services_degraded", this, agg -> agg.getSummary().degradedCount())
                .description("Number of monitored NexusPay services currently DEGRADED")
                .register(meterRegistry);
        Gauge.builder("nexuspay_platform_services_down", this, agg -> agg.getSummary().downCount())
                .description("Number of monitored NexusPay services currently DOWN")
                .register(meterRegistry);
    }

    private void registerServiceGauges(ServiceState state) {
        Gauge.builder("nexuspay_service_up", state, s -> s.gaugeStatus())
                .description("Service health status (1=UP, 0.5=DEGRADED, 0=DOWN/UNKNOWN)")
                .tag("service", state.target.getId())
                .tag("tier", state.target.getTier())
                .register(meterRegistry);

        Gauge.builder("nexuspay_service_health_latency_ms", state, s -> s.lastLatencyMs)
                .description("Last observed /actuator/health probe latency in milliseconds")
                .tag("service", state.target.getId())
                .tag("tier", state.target.getTier())
                .register(meterRegistry);
    }

    public synchronized void recordBatch(List<ProbeResult> results) {
        Instant batchTime = null;
        for (ProbeResult result : results) {
            recordInternal(result);
            if (batchTime == null || (result.checkedAt() != null && result.checkedAt().isAfter(batchTime))) {
                batchTime = result.checkedAt();
            }
        }
        if (batchTime != null) {
            lastPolledAt = batchTime;
        }
    }

    public synchronized void record(ProbeResult result) {
        recordInternal(result);
        if (result.checkedAt() != null && (lastPolledAt == null || result.checkedAt().isAfter(lastPolledAt))) {
            lastPolledAt = result.checkedAt();
        }
    }

    private void recordInternal(ProbeResult result) {
        ServiceState state = states.get(result.serviceId());
        if (state == null) {
            MonitorProperties.TargetConfig adHoc = new MonitorProperties.TargetConfig(
                    result.serviceId(), result.serviceName(), result.tier(), result.url(), ""
            );
            state = new ServiceState(adHoc);
            states.put(result.serviceId(), state);
            registerServiceGauges(state);
        }

        HealthStatus previousStatus = state.status;
        Instant previousChangedAt = state.lastChangedAt;
        Instant checkedAt = result.checkedAt() != null ? result.checkedAt() : Instant.now();

        state.status = result.status();
        state.httpStatus = result.httpStatus();
        state.lastLatencyMs = Math.max(0L, result.latencyMs());
        state.lastCheckedAt = checkedAt;
        state.lastMessage = result.message();
        state.components = result.components() != null ? List.copyOf(result.components()) : List.of();

        if (result.status() == HealthStatus.UP) {
            state.consecutiveFailures = 0;
        } else if (result.status() == HealthStatus.DOWN || result.status() == HealthStatus.DEGRADED) {
            state.consecutiveFailures++;
        }

        state.history.addLast(new HeartbeatTick(
                checkedAt,
                result.status(),
                state.lastLatencyMs,
                result.httpStatus(),
                result.message()
        ));
        int maxHistory = Math.max(1, properties.getHistorySize());
        while (state.history.size() > maxHistory) {
            state.history.removeFirst();
        }

        if (previousStatus != result.status()) {
            boolean emitIncident = previousStatus != HealthStatus.UNKNOWN
                    || result.status() == HealthStatus.DOWN
                    || result.status() == HealthStatus.DEGRADED;
            if (emitIncident) {
                Long durationSeconds = null;
                if (previousStatus != HealthStatus.UNKNOWN && previousChangedAt != null) {
                    durationSeconds = Math.max(0L, Duration.between(previousChangedAt, checkedAt).getSeconds());
                }
                IncidentSeverity severity = switch (result.status()) {
                    case DOWN -> IncidentSeverity.CRITICAL;
                    case DEGRADED, UNKNOWN -> IncidentSeverity.WARNING;
                    case UP -> IncidentSeverity.INFO;
                };
                incidents.addFirst(new IncidentEntry(
                        UUID.randomUUID().toString(),
                        state.target.getId(),
                        state.target.getName(),
                        state.target.getTier(),
                        previousStatus,
                        result.status(),
                        severity,
                        checkedAt,
                        durationSeconds,
                        result.message()
                ));
                int maxIncidents = Math.max(1, properties.getMaxIncidents());
                while (incidents.size() > maxIncidents) {
                    incidents.removeLast();
                }
            }
            state.lastChangedAt = checkedAt;
        }
    }

    public synchronized PlatformSummary getSummary() {
        int total = states.size();
        int up = 0;
        int degraded = 0;
        int down = 0;
        int unknown = 0;
        double uptimeSum = 0.0;
        double latencySum = 0.0;
        int polledServices = 0;
        Set<String> tiers = new LinkedHashSet<>();

        for (ServiceState state : states.values()) {
            tiers.add(state.target.getTier());
            switch (state.status) {
                case UP -> up++;
                case DEGRADED -> degraded++;
                case DOWN -> down++;
                case UNKNOWN -> unknown++;
            }
            if (!state.history.isEmpty()) {
                uptimeSum += computeUptimePercent(state.history);
                latencySum += state.lastLatencyMs;
                polledServices++;
            }
        }

        double uptimePercent = polledServices > 0 ? round2(uptimeSum / polledServices) : 0.0;
        double avgLatencyMs = polledServices > 0 ? round1(latencySum / polledServices) : 0.0;
        PlatformStatus overall = PlatformStatus.compute(total, degraded, down, unknown);
        int activeIncidents = degraded + down;

        return new PlatformSummary(
                overall,
                total,
                up,
                degraded,
                down,
                unknown,
                uptimePercent,
                avgLatencyMs,
                lastPolledAt,
                activeIncidents,
                properties.getPollInterval().getSeconds(),
                List.copyOf(tiers)
        );
    }

    public synchronized List<ServiceStatusSnapshot> getServices(String tier, String status, String query) {
        String tierFilter = normalize(tier);
        String statusFilter = normalize(status);
        String qFilter = normalize(query);

        List<ServiceStatusSnapshot> result = new ArrayList<>();
        for (ServiceState state : states.values()) {
            if (tierFilter != null && !state.target.getTier().toLowerCase(Locale.ROOT).equals(tierFilter)) {
                continue;
            }
            if (statusFilter != null && !state.status.name().toLowerCase(Locale.ROOT).equals(statusFilter)) {
                continue;
            }
            if (qFilter != null) {
                String haystack = (state.target.getId() + " " + state.target.getName() + " "
                        + state.target.getTier() + " " + state.target.getDescription()).toLowerCase(Locale.ROOT);
                if (!haystack.contains(qFilter)) {
                    continue;
                }
            }
            result.add(toSnapshot(state));
        }
        return result;
    }

    public synchronized Optional<ServiceStatusSnapshot> getService(String serviceId) {
        ServiceState state = states.get(serviceId);
        return state != null ? Optional.of(toSnapshot(state)) : Optional.empty();
    }

    public synchronized List<IncidentEntry> getIncidents(int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, properties.getMaxIncidents()));
        List<IncidentEntry> list = new ArrayList<>(Math.min(effectiveLimit, incidents.size()));
        int count = 0;
        for (IncidentEntry entry : incidents) {
            if (count++ >= effectiveLimit) {
                break;
            }
            list.add(entry);
        }
        return list;
    }

    private ServiceStatusSnapshot toSnapshot(ServiceState state) {
        List<HeartbeatTick> ticks = List.copyOf(state.history);
        long[] latencies = ticks.stream().mapToLong(HeartbeatTick::latencyMs).toArray();
        double avgLatency = computeAvg(latencies);
        long p95Latency = computeP95(latencies);
        double uptimePercent = computeUptimePercent(state.history);

        return new ServiceStatusSnapshot(
                state.target.getId(),
                state.target.getName(),
                state.target.getTier(),
                state.target.healthEndpoint(),
                state.target.getDescription(),
                state.status,
                state.httpStatus,
                state.lastLatencyMs,
                avgLatency,
                p95Latency,
                uptimePercent,
                state.consecutiveFailures,
                state.lastCheckedAt,
                state.lastChangedAt,
                state.lastMessage,
                state.components,
                ticks
        );
    }

    private static double computeUptimePercent(Deque<HeartbeatTick> history) {
        if (history.isEmpty()) {
            return 0.0;
        }
        double score = 0.0;
        for (HeartbeatTick tick : history) {
            score += tick.status().gaugeValue();
        }
        return round2((score / history.size()) * 100.0);
    }

    private static double computeAvg(long[] values) {
        if (values.length == 0) {
            return 0.0;
        }
        long sum = 0;
        for (long v : values) {
            sum += v;
        }
        return round1((double) sum / values.length);
    }

    private static long computeP95(long[] values) {
        if (values.length == 0) {
            return 0L;
        }
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        int idx = (int) Math.ceil(0.95 * sorted.length) - 1;
        idx = Math.max(0, Math.min(idx, sorted.length - 1));
        return sorted[idx];
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static final class ServiceState {
        final MonitorProperties.TargetConfig target;
        volatile HealthStatus status = HealthStatus.UNKNOWN;
        int httpStatus = 0;
        volatile long lastLatencyMs = 0L;
        int consecutiveFailures = 0;
        Instant lastCheckedAt;
        Instant lastChangedAt;
        String lastMessage = "Awaiting initial probe";
        List<ComponentHealth> components = List.of();
        final Deque<HeartbeatTick> history = new ArrayDeque<>();

        ServiceState(MonitorProperties.TargetConfig target) {
            this.target = target;
        }

        double gaugeStatus() {
            return status.gaugeValue();
        }
    }
}
