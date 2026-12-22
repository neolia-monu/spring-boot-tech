package io.nexuspay.status.service;

import io.nexuspay.status.config.MonitorProperties;
import io.nexuspay.status.model.ComponentHealth;
import io.nexuspay.status.model.HealthStatus;
import io.nexuspay.status.model.PlatformSummary;
import io.nexuspay.status.model.ProbeResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class ServiceHealthPoller {

    private static final Logger log = LoggerFactory.getLogger(ServiceHealthPoller.class);

    private final MonitorProperties properties;
    private final HealthStatusAggregator aggregator;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ReentrantLock pollLock = new ReentrantLock();

    public ServiceHealthPoller(
            MonitorProperties properties,
            HealthStatusAggregator aggregator,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.aggregator = aggregator;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getRequestTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Scheduled(
            initialDelayString = "${nexuspay.monitor.initial-delay:1s}",
            fixedDelayString = "${nexuspay.monitor.poll-interval:15s}"
    )
    public void scheduledPoll() {
        if (!properties.isPollingEnabled()) {
            return;
        }
        try {
            pollAll();
        } catch (Exception ex) {
            log.warn("Scheduled health poll failed: {}", ex.getMessage());
        }
    }

    public PlatformSummary pollAll() {
        pollLock.lock();
        try {
            List<MonitorProperties.TargetConfig> targets = properties.getTargets();
            if (targets.isEmpty()) {
                return aggregator.getSummary();
            }

            List<ProbeResult> results = new ArrayList<>(targets.size());
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ProbeResult>> futures = new ArrayList<>(targets.size());
                for (MonitorProperties.TargetConfig target : targets) {
                    futures.add(executor.submit(() -> probe(target)));
                }
                for (int i = 0; i < futures.size(); i++) {
                    MonitorProperties.TargetConfig target = targets.get(i);
                    try {
                        results.add(futures.get(i).get());
                    } catch (Exception ex) {
                        results.add(new ProbeResult(
                                target.getId(),
                                target.getName(),
                                target.getTier(),
                                target.healthEndpoint(),
                                HealthStatus.DOWN,
                                0,
                                properties.getRequestTimeout().toMillis(),
                                Instant.now(),
                                "Probe execution error: " + rootMessage(ex),
                                List.of()
                        ));
                    }
                }
            }

            aggregator.recordBatch(results);
            return aggregator.getSummary();
        } finally {
            pollLock.unlock();
        }
    }

    private ProbeResult probe(MonitorProperties.TargetConfig target) {
        String endpoint = target.healthEndpoint();
        long startNanos = System.nanoTime();
        Instant checkedAt = Instant.now();

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(properties.getRequestTimeout())
                    .header("Accept", "application/json")
                    .header("User-Agent", "NexusPay-Internal-Status-Monitor/1.0")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            int httpCode = response.statusCode();
            String body = response.body();

            return parseResponse(target, endpoint, checkedAt, httpCode, latencyMs, body);
        } catch (HttpTimeoutException ex) {
            long latencyMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            return new ProbeResult(
                    target.getId(),
                    target.getName(),
                    target.getTier(),
                    endpoint,
                    HealthStatus.DOWN,
                    0,
                    latencyMs,
                    checkedAt,
                    "Timeout after " + properties.getRequestTimeout().toMillis() + "ms",
                    List.of()
            );
        } catch (Exception ex) {
            long latencyMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return new ProbeResult(
                    target.getId(),
                    target.getName(),
                    target.getTier(),
                    endpoint,
                    HealthStatus.DOWN,
                    0,
                    latencyMs,
                    checkedAt,
                    rootMessage(ex),
                    List.of()
            );
        }
    }

    private ProbeResult parseResponse(
            MonitorProperties.TargetConfig target,
            String endpoint,
            Instant checkedAt,
            int httpCode,
            long latencyMs,
            String body
    ) {
        String rawStatus = null;
        List<ComponentHealth> components = List.of();
        String message = "HTTP " + httpCode;

        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(body);
                if (root != null && root.isObject()) {
                    JsonNode statusNode = root.get("status");
                    if (statusNode != null && !statusNode.isNull()) {
                        rawStatus = statusNode.asString();
                        message = rawStatus + " (HTTP " + httpCode + ")";
                    }
                    JsonNode componentsNode = root.get("components");
                    if (componentsNode != null && componentsNode.isObject()) {
                        components = parseComponents(componentsNode);
                    }
                }
            } catch (Exception ex) {
                message = "HTTP " + httpCode + " (non-JSON body)";
            }
        }

        HealthStatus status = HealthStatus.fromActuatorStatus(rawStatus, httpCode);
        return new ProbeResult(
                target.getId(),
                target.getName(),
                target.getTier(),
                endpoint,
                status,
                httpCode,
                latencyMs,
                checkedAt,
                message,
                components
        );
    }

    private List<ComponentHealth> parseComponents(JsonNode componentsNode) {
        List<ComponentHealth> list = new ArrayList<>();
        for (Map.Entry<String, JsonNode> entry : componentsNode.properties()) {
            String name = entry.getKey();
            JsonNode value = entry.getValue();
            if (value == null || !value.isObject()) {
                continue;
            }
            String compRawStatus = value.has("status") && !value.get("status").isNull()
                    ? value.get("status").asString()
                    : "UNKNOWN";
            HealthStatus compStatus = HealthStatus.fromComponentStatus(compRawStatus);
            Map<String, Object> details = new LinkedHashMap<>();
            JsonNode detailsNode = value.get("details");
            if (detailsNode != null && detailsNode.isObject()) {
                for (Map.Entry<String, JsonNode> detailEntry : detailsNode.properties()) {
                    details.put(detailEntry.getKey(), toSimpleValue(detailEntry.getValue()));
                }
            }
            list.add(new ComponentHealth(name, compStatus, details));
        }
        return list;
    }

    private static Object toSimpleValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isString()) {
            return node.asString();
        }
        return node.toString();
    }

    private static String rootMessage(Throwable ex) {
        Throwable cursor = ex;
        while (cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        String msg = cursor.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : cursor.getClass().getSimpleName();
    }
}
