package io.nexuspay.fraud;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.Topics;
import io.nexuspay.fraud.repository.FraudAlertRepository;
import io.nexuspay.fraud.repository.ProcessedFraudEventRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
                "spring.cloud.vault.enabled=false"
        }
)
@Testcontainers
class FraudScoringServiceIntegrationIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("nexuspay")
            .withUsername("nexuspay")
            .withPassword("nexuspay");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.0")
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://0.0.0.0:9092,BROKER://0.0.0.0:9093,CONTROLLER://localhost:9094");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private FraudAlertRepository fraudAlertRepository;

    @Autowired
    private ProcessedFraudEventRepository processedFraudEventRepository;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void ledgerEventTriggersHybridEvaluationPersistsAlertPublishesKafkaAndDeduplicates() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        String correlationId = "corr-fraud-it-" + UUID.randomUUID();
        String traceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

        String suspiciousPayload = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 25000.0000,
                  "currency": "USD",
                  "description": "urgent-wire to sanctioned shell",
                  "sourceOwnerName": "Alice",
                  "destinationOwnerName": "Shell Corp",
                  "occurredAt": "2026-12-22T16:10:00Z"
                }
                """.formatted(eventId, transferId, src, dst);

        publish(Topics.LEDGER_EVENTS_V1, transferId.toString(), suspiciousPayload, correlationId, traceParent);
        awaitTrue(() -> processedFraudEventRepository.existsById(eventId), Duration.ofSeconds(20));
        awaitTrue(() -> fraudAlertRepository.findAll().stream().anyMatch(a -> transferId.equals(a.getTransferId())),
                Duration.ofSeconds(15));

        List<ConsumerRecord<String, String>> alerts = consumeFraudAlerts(Duration.ofSeconds(15));
        assertThat(alerts).anySatisfy(record -> {
            assertThat(record.topic()).isEqualTo("fraud.alerts.v1");
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(correlationId);
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.TRACEPARENT).value(), StandardCharsets.UTF_8))
                    .isEqualTo(traceParent);
            JsonNode json = jsonMapper.readTree(record.value());
            assertThat(json.get("eventType").asText()).isEqualTo("FRAUD_ALERT_RAISED");
            assertThat(json.get("transferId").asText()).isEqualTo(transferId.toString());
            assertThat(json.get("finalScore").asInt()).isGreaterThanOrEqualTo(60);
        });

        long countAfterFirst = fraudAlertRepository.findAll().stream()
                .filter(a -> transferId.equals(a.getTransferId()))
                .count();
        assertThat(countAfterFirst).isEqualTo(1);

        // Duplicate event with identical eventId must be ignored
        publish(Topics.LEDGER_EVENTS_V1, transferId.toString(), suspiciousPayload, correlationId, traceParent);
        Thread.sleep(1500);
        long countAfterDuplicate = fraudAlertRepository.findAll().stream()
                .filter(a -> transferId.equals(a.getTransferId()))
                .count();
        assertThat(countAfterDuplicate).isEqualTo(1);

        // REST API checks
        HttpResponse<String> listResp = httpGet("/api/v1/fraud/alerts");
        assertThat(listResp.statusCode()).isEqualTo(200);
        JsonNode listJson = jsonMapper.readTree(listResp.body());
        assertThat(listJson.isArray()).isTrue();
        String alertId = listJson.get(0).get("id").asText();

        HttpResponse<String> getResp = httpGet("/api/v1/fraud/alerts/" + alertId);
        assertThat(getResp.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(getResp.body()).get("finalScore").asInt()).isGreaterThanOrEqualTo(60);

        String dryRunBody = """
                {
                  "amount": 50.00,
                  "currency": "USD",
                  "description": "Routine coffee",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());
        HttpResponse<String> evalResp = httpPost("/api/v1/fraud/evaluate", dryRunBody);
        assertThat(evalResp.statusCode()).isEqualTo(200);
        JsonNode evalJson = jsonMapper.readTree(evalResp.body());
        assertThat(evalJson.get("dryRun").asBoolean()).isTrue();
        assertThat(evalJson.get("alertRaised").asBoolean()).isFalse();

        // Prometheus metrics exposed
        HttpResponse<String> metricsResp = httpGet("/actuator/prometheus");
        assertThat(metricsResp.statusCode()).isEqualTo(200);
        assertThat(metricsResp.body()).contains("nexuspay_fraud_alerts_total");
        assertThat(metricsResp.body()).contains("nexuspay_fraud_score");
    }

    private HttpResponse<String> httpGet(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> httpPost(String path, String jsonBody) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private void publish(String topic, String key, String value, String correlationId, String traceParent) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, value);
            record.headers().add(CorrelationHeaders.CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
            record.headers().add(CorrelationHeaders.TRACEPARENT, traceParent.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish test message", ex);
        }
    }

    private List<ConsumerRecord<String, String>> consumeFraudAlerts(Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "fraud-alert-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("fraud.alerts.v1"));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline && collected.isEmpty()) {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(300));
                batch.forEach(collected::add);
            }
        }
        return collected;
    }

    private void awaitTrue(java.util.function.BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        assertThat(condition.getAsBoolean()).as("Condition did not become true within " + timeout).isTrue();
    }
}
