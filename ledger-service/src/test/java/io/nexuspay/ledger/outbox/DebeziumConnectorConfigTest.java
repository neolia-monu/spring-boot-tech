package io.nexuspay.ledger.outbox;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DebeziumConnectorConfigTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void connectorConfigDefinesValidPostgresEventRouterAndStringConverterSettings() throws Exception {
        Path connectorPath = resolveConnectorPath();
        assertThat(connectorPath).exists();

        JsonNode root = objectMapper.readTree(Files.readString(connectorPath));
        assertThat(root.path("name").asText()).isEqualTo("nexuspay-ledger-outbox-connector");

        JsonNode config = root.path("config");
        assertThat(config.isObject()).isTrue();

        assertThat(config.path("connector.class").asText())
                .isEqualTo("io.debezium.connector.postgresql.PostgresConnector");
        assertThat(config.path("plugin.name").asText()).isEqualTo("pgoutput");
        assertThat(config.path("publication.name").asText()).isEqualTo("nexuspay_outbox_pub");
        assertThat(config.path("table.include.list").asText()).isEqualTo("public.outbox_events");
        assertThat(config.path("skipped.operations").asText()).isEqualTo("u,d,t");

        assertThat(config.path("transforms").asText()).isEqualTo("outbox");
        assertThat(config.path("transforms.outbox.type").asText())
                .isEqualTo("io.debezium.transforms.outbox.EventRouter");
        assertThat(config.path("transforms.outbox.route.by.field").asText()).isEqualTo("topic");
        assertThat(config.path("transforms.outbox.route.topic.replacement").asText())
                .isEqualTo("${routedByValue}");
        assertThat(config.path("transforms.outbox.table.field.event.id").asText()).isEqualTo("event_id");
        assertThat(config.path("transforms.outbox.table.field.event.key").asText()).isEqualTo("aggregate_id");
        assertThat(config.path("transforms.outbox.table.field.event.payload").asText()).isEqualTo("payload");
        // omitted intentionally: Postgres TIMESTAMPTZ is decoded as ZonedTimestamp (String), while Debezium 2.7.3 EventRouter requires INT64
        assertThat(config.has("transforms.outbox.table.field.event.timestamp")).isFalse();
        assertThat(config.path("transforms.outbox.table.expand.json.payload").asText()).isEqualTo("false");

        String additionalPlacement = config.path("transforms.outbox.table.fields.additional.placement").asText();
        assertThat(additionalPlacement)
                .contains("event_id:header:X-Event-Id")
                .contains("event_type:header:X-Event-Type")
                .contains("correlation_id:header:X-Correlation-Id")
                .contains("trace_parent:header:traceparent");

        // Must match LedgerEventsKafkaListener ConsumerRecord<String, String> expectations
        assertThat(config.path("key.converter").asText())
                .isEqualTo("org.apache.kafka.connect.storage.StringConverter");
        assertThat(config.path("value.converter").asText())
                .isEqualTo("org.apache.kafka.connect.storage.StringConverter");
        assertThat(config.path("value.converter.schemas.enable").asText()).isEqualTo("false");
    }

    private Path resolveConnectorPath() {
        Path fromModule = Path.of("..", "docker", "debezium", "ledger-outbox-connector.json");
        if (Files.exists(fromModule)) {
            return fromModule;
        }
        return Path.of("docker", "debezium", "ledger-outbox-connector.json");
    }
}
