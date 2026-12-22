package io.nexuspay.status.api;

import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.status.model.IncidentEntry;
import io.nexuspay.status.model.PlatformSummary;
import io.nexuspay.status.model.ServiceStatusSnapshot;
import io.nexuspay.status.service.HealthStatusAggregator;
import io.nexuspay.status.service.ServiceHealthPoller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/internal/api/v1/status")
public class InternalStatusController {

    private final HealthStatusAggregator aggregator;
    private final ServiceHealthPoller poller;

    public InternalStatusController(HealthStatusAggregator aggregator, ServiceHealthPoller poller) {
        this.aggregator = aggregator;
        this.poller = poller;
    }

    @GetMapping("/summary")
    public PlatformSummary getSummary() {
        return aggregator.getSummary();
    }

    @GetMapping("/services")
    public List<ServiceStatusSnapshot> getServices(
            @RequestParam(required = false) String tier,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q
    ) {
        return aggregator.getServices(tier, status, q);
    }

    @GetMapping("/services/{serviceId}")
    public ServiceStatusSnapshot getService(@PathVariable String serviceId) {
        return aggregator.getService(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Monitored service not found: " + serviceId));
    }

    @PostMapping("/poll")
    public PlatformSummary pollNow() {
        return poller.pollAll();
    }

    @GetMapping("/incidents")
    public List<IncidentEntry> getIncidents(@RequestParam(defaultValue = "100") int limit) {
        return aggregator.getIncidents(limit);
    }
}
