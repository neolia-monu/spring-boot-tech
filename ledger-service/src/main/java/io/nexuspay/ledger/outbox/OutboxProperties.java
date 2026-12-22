package io.nexuspay.ledger.outbox;

import io.nexuspay.common.event.Topics;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "nexuspay.ledger.outbox")
public class OutboxProperties {

    private OutboxRelayMode mode = OutboxRelayMode.POLLING;
    private String topic = Topics.LEDGER_EVENTS_V1;
    private long pollIntervalMs = 1000L;
    private int batchSize = 50;
    private int maxRetries = 5;
    private String publicationName = "nexuspay_outbox_pub";

    public OutboxRelayMode getMode() {
        return mode;
    }

    public void setMode(OutboxRelayMode mode) {
        this.mode = mode;
    }

    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public String getPublicationName() {
        return publicationName;
    }

    public void setPublicationName(String publicationName) {
        this.publicationName = publicationName;
    }
}
