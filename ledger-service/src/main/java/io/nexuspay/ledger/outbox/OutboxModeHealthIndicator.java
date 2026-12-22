package io.nexuspay.ledger.outbox;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("outboxMode")
public class OutboxModeHealthIndicator implements HealthIndicator {

    private final OutboxProperties outboxProperties;
    private final ObjectProvider<OutboxRelayPublisher> outboxRelayPublisherProvider;

    public OutboxModeHealthIndicator(
            OutboxProperties outboxProperties,
            ObjectProvider<OutboxRelayPublisher> outboxRelayPublisherProvider
    ) {
        this.outboxProperties = outboxProperties;
        this.outboxRelayPublisherProvider = outboxRelayPublisherProvider;
    }

    @Override
    public Health health() {
        OutboxRelayMode mode = outboxProperties.getMode();
        boolean pollingEnabled = mode == OutboxRelayMode.POLLING
                && outboxRelayPublisherProvider.getIfAvailable() != null;

        return Health.up()
                .withDetail("mode", mode.name().toLowerCase())
                .withDetail("topic", outboxProperties.getTopic())
                .withDetail("publicationName", outboxProperties.getPublicationName())
                .withDetail("pollingEnabled", pollingEnabled)
                .build();
    }
}
