package io.nexuspay.ledger;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.outbox.OutboxModeHealthIndicator;
import io.nexuspay.ledger.outbox.OutboxRelayPublisher;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.cloud.config.enabled=false",
                "spring.cloud.consul.enabled=false",
                "spring.cloud.consul.discovery.enabled=false",
                "spring.cloud.vault.enabled=false",
                "nexuspay.ledger.outbox.mode=cdc"
        }
)
class DebeziumOutboxCdcIT {

    private static final Network NETWORK = Network.newNetwork();

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withNetwork(NETWORK)
            .withNetworkAliases("postgres")
            .withDatabaseName("nexuspay")
            .withUsername("nexuspay")
            .withPassword("nexuspay")
            .withCommand(
                    "postgres",
                    "-c", "wal_level=logical",
                    "-c", "max_replication_slots=4",
                    "-c", "max_wal_senders=4"
            );

    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.0")
            .withNetwork(NETWORK)
            .withNetworkAliases("kafka")
            // Work around Kafka 3.9.0 KRaft StorageTool rejecting 0.0.0.0 on CONTROLLER listener
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://0.0.0.0:9092,BROKER://0.0.0.0:9093,CONTROLLER://localhost:9094");

    private static GenericContainer<?> debeziumConnect;

    static {
        POSTGRES.start();
        KAFKA.start();
        String kafkaInternalBootstrap = KAFKA.getContainerInfo().getConfig().getHostName() + ":9093";
        debeziumConnect = new GenericContainer<>("quay.io/debezium/connect:2.7.3.Final")
                .withNetwork(NETWORK)
                .withNetworkAliases("debezium-connect")
                .withExposedPorts(8083)
                .withEnv("BOOTSTRAP_SERVERS", kafkaInternalBootstrap)
                .withEnv("GROUP_ID", "nexuspay-debezium-it")
                .withEnv("CONFIG_STORAGE_TOPIC", "nexuspay_connect_configs")
                .withEnv("OFFSET_STORAGE_TOPIC", "nexuspay_connect_offsets")
                .withEnv("STATUS_STORAGE_TOPIC", "nexuspay_connect_statuses")
                .withEnv("CONFIG_STORAGE_REPLICATION_FACTOR", "1")
                .withEnv("OFFSET_STORAGE_REPLICATION_FACTOR", "1")
                .withEnv("STATUS_STORAGE_REPLICATION_FACTOR", "1")
                .waitingFor(Wait.forHttp("/connectors").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(2)));
        debeziumConnect.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @AfterAll
    static void tearDown() {
        if (debeziumConnect != null) {
            debeziumConnect.stop();
        }
        KAFKA.stop();
        POSTGRES.stop();
        NETWORK.close();
    }

    @LocalServerPort
    private int port;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private OutboxModeHealthIndicator outboxModeHealthIndicator;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void streamsTransferOutboxEventFromPostgresWalToKafkaWithoutPolling() throws Exception {
        // Verify polling relay bean is disabled in CDC mode
        assertThat(applicationContext.getBeansOfType(OutboxRelayPublisher.class)).isEmpty();

        Health health = outboxModeHealthIndicator.health();
        assertThat(health.getDetails())
                .containsEntry("mode", "cdc")
                .containsEntry("pollingEnabled", false)
                .containsEntry("publicationName", "nexuspay_outbox_pub");

        // Register real connector JSON pointing at Testcontainers Postgres
        registerConnectorAndWaitUntilRunning();

        // Execute real accounts + transfer via REST API
        String aliceId = createAccount("ACC-CDC-ALICE", "Alice CDC", "1000.00");
        String bobId = createAccount("ACC-CDC-BOB", "Bob CDC", "200.00");

        String idempotencyKey = "idem-cdc-" + UUID.randomUUID();
        String correlationId = "corr-cdc-" + UUID.randomUUID();
        String traceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String transferBody = """
                {
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 125.00,
                  "currency": "USD",
                  "description": "Debezium WAL CDC Settlement"
                }
                """.formatted(aliceId, bobId);

        HttpResponse<String> response = postTransfer(transferBody, idempotencyKey, correlationId, traceParent);
        assertThat(response.statusCode()).isEqualTo(201);
        String transferId = jsonMapper.readTree(response.body()).get("transferId").asText();

        // Confirm outbox row stays PENDING in Postgres (no polling relay touched it)
        OutboxEventEntity transferOutbox = outboxEventRepository.findAll().stream()
                .filter(e -> "TRANSFER_POSTED".equals(e.getEventType()) && transferId.equals(e.getAggregateId()))
                .findFirst()
                .orElseThrow();
        assertThat(transferOutbox.getStatus()).isEqualTo(OutboxEvent.OutboxStatus.PENDING);
        assertThat(transferOutbox.getPublishedAt()).isNull();

        // Consume event from Kafka topic ledger.events.v1 emitted by Debezium WAL CDC
        List<ConsumerRecord<String, String>> records = consumeUntilTransferFound(
                Topics.LEDGER_EVENTS_V1,
                transferId,
                Duration.ofSeconds(30)
        );

        ConsumerRecord<String, String> transferRecord = records.stream()
                .filter(r -> transferId.equals(r.key()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Expected Debezium CDC event for transfer " + transferId + " but received " + records.size()
                                + " records. Topics=" + listTopics()
                                + "\nDebezium logs tail:\n" + tailLogs(debeziumConnect.getLogs(), 120)
                ));

        // Verify raw JSON payload matches outbox_events.payload
        JsonNode expectedPayload = jsonMapper.readTree(transferOutbox.getPayload());
        JsonNode actualPayload = jsonMapper.readTree(transferRecord.value());
        assertThat(actualPayload).isEqualTo(expectedPayload);

        // Verify headers mapped by Debezium EventRouter SMT
        assertThat(headerValue(transferRecord, "X-Event-Id"))
                .isEqualTo(transferOutbox.getEventId().toString());
        assertThat(headerValue(transferRecord, "X-Event-Type"))
                .isEqualTo("TRANSFER_POSTED");
        assertThat(headerValue(transferRecord, CorrelationHeaders.CORRELATION_ID))
                .isEqualTo(correlationId);
        assertThat(headerValue(transferRecord, CorrelationHeaders.TRACEPARENT))
                .isEqualTo(traceParent);
    }

    private void registerConnectorAndWaitUntilRunning() throws Exception {
        Path connectorPath = resolveConnectorPath();
        JsonNode root = jsonMapper.readTree(Files.readString(connectorPath));
        ObjectNode config = (ObjectNode) root.get("config");
        config.put("database.hostname", "postgres");
        config.put("database.port", "5432");
        config.put("database.user", POSTGRES.getUsername());
        config.put("database.password", POSTGRES.getPassword());
        config.put("database.dbname", POSTGRES.getDatabaseName());

        String connectBaseUrl = "http://" + debeziumConnect.getHost() + ":" + debeziumConnect.getMappedPort(8083);
        String connectorName = root.get("name").asText();

        HttpRequest registerReq = HttpRequest.newBuilder()
                .uri(URI.create(connectBaseUrl + "/connectors"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(root)))
                .build();
        HttpResponse<String> registerResp = httpClient.send(registerReq, HttpResponse.BodyHandlers.ofString());
        assertThat(registerResp.statusCode())
                .as("Connector registration response: %s", registerResp.body())
                .isIn(200, 201);

        long deadline = System.currentTimeMillis() + Duration.ofSeconds(60).toMillis();
        String lastStatusBody = "";
        while (System.currentTimeMillis() < deadline) {
            HttpRequest statusReq = HttpRequest.newBuilder()
                    .uri(URI.create(connectBaseUrl + "/connectors/" + connectorName + "/status"))
                    .GET()
                    .build();
            HttpResponse<String> statusResp = httpClient.send(statusReq, HttpResponse.BodyHandlers.ofString());
            lastStatusBody = statusResp.body();
            if (statusResp.statusCode() == 200) {
                JsonNode statusJson = jsonMapper.readTree(lastStatusBody);
                String connectorState = statusJson.path("connector").path("state").asText();
                JsonNode tasks = statusJson.path("tasks");
                if ("RUNNING".equals(connectorState)
                        && tasks.isArray()
                        && !tasks.isEmpty()
                        && "RUNNING".equals(tasks.get(0).path("state").asText())) {
                    return;
                }
                if (tasks.isArray() && !tasks.isEmpty() && "FAILED".equals(tasks.get(0).path("state").asText())) {
                    throw new AssertionError("Debezium connector task failed: " + lastStatusBody);
                }
            }
            Thread.sleep(500);
        }
        throw new AssertionError("Timed out waiting for Debezium connector RUNNING. Last status: " + lastStatusBody);
    }

    private Path resolveConnectorPath() {
        Path fromModule = Path.of("..", "docker", "debezium", "ledger-outbox-connector.json");
        if (Files.exists(fromModule)) {
            return fromModule;
        }
        return Path.of("docker", "debezium", "ledger-outbox-connector.json");
    }

    private String createAccount(String number, String owner, String balance) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/ledger/accounts"))
                .header("Content-Type", "application/json")
                .header(CorrelationHeaders.CORRELATION_ID, "corr-setup-" + number)
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {
                          "accountNumber": "%s",
                          "ownerName": "%s",
                          "currency": "USD",
                          "initialBalance": %s
                        }
                        """.formatted(number, owner, balance)))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(201);
        return jsonMapper.readTree(resp.body()).get("id").asText();
    }

    private HttpResponse<String> postTransfer(String body, String idempotencyKey, String correlationId, String traceParent) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/ledger/transfers"))
                .header("Content-Type", "application/json")
                .header(CorrelationHeaders.IDEMPOTENCY_KEY, idempotencyKey)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .header(CorrelationHeaders.TRACEPARENT, traceParent)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private List<ConsumerRecord<String, String>> consumeUntilTransferFound(String topic, String transferId, Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "ledger-cdc-it-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(300));
                for (ConsumerRecord<String, String> record : batch) {
                    collected.add(record);
                    if (transferId.equals(record.key())) {
                        return collected;
                    }
                }
            }
        }
        return collected;
    }

    private String listTopics() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(props)) {
            return admin.listTopics().names().get().toString();
        } catch (Exception ex) {
            return "error:" + ex.getMessage();
        }
    }

    private String tailLogs(String logs, int lines) {
        if (logs == null || logs.isBlank()) {
            return "<empty>";
        }
        String[] all = logs.split("\\R");
        int start = Math.max(0, all.length - lines);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < all.length; i++) {
            sb.append(all[i]).append('\n');
        }
        return sb.toString();
    }

    private String headerValue(ConsumerRecord<String, String> record, String headerName) {
        Header header = record.headers().lastHeader(headerName);
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
