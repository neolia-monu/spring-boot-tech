package io.nexuspay.saga.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "nexuspay.saga")
public class SagaProperties {

    private Topics topics = new Topics();

    public Topics getTopics() { return topics; }
    public void setTopics(Topics topics) { this.topics = topics; }

    public static class Topics {
        private String sagaEvents = "saga.events.v1";

        public String getSagaEvents() { return sagaEvents; }
        public void setSagaEvents(String sagaEvents) { this.sagaEvents = sagaEvents; }
    }
}
