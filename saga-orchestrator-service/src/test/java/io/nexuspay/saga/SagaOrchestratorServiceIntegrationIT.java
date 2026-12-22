package io.nexuspay.saga;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.saga.repository.CrossBorderSagaRepository;
import io.nexuspay.saga.repository.SagaStepLogRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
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
class SagaOrchestratorServiceIntegrationIT {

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
    private CrossBorderSagaRepository sagaRepository;

    @Autowired
    private SagaStepLogRepository stepLogRepository;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void happyPathAndCompensatingSagasPersistStepLogsAndPublishKafkaEvents() throws Exception {
        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        String corrHappy = "corr-saga-ok-" + UUID.randomUUID();
        String traceHappy = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String idemHappy = "idem-ok-" + UUID.randomUUID();

        String happyBody = """
                {
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 1200.00,
                  "sourceCurrency": "USD",
                  "targetCurrency": "EUR",
                  "description": "Cross-border supplier payment"
                }
                """.formatted(src, dst);

        HttpResponse<String> okResp = httpPost("/api/v1/sagas/cross-border", happyBody, idemHappy, corrHappy, traceHappy);
        assertThat(okResp.statusCode()).isEqualTo(201);
        JsonNode okJson = jsonMapper.readTree(okResp.body());
        UUID happySagaId = UUID.fromString(okJson.get("id").asText());
        assertThat(okJson.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(okJson.get("stepLogs").size()).isGreaterThanOrEqualTo(4);

        // Idempotent replay returns same saga id
        HttpResponse<String> replayResp = httpPost("/api/v1/sagas/cross-border", happyBody, idemHappy, corrHappy + "-replay", traceHappy);
        assertThat(replayResp.statusCode()).isIn(200, 201);
        assertThat(jsonMapper.readTree(replayResp.body()).get("id").asText()).isEqualTo(happySagaId.toString());

        // Trigger full reverse compensation (failure after rail clear)
        String corrComp = "corr-saga-comp-" + UUID.randomUUID();
        String compBody = """
                {
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 800.00,
                  "sourceCurrency": "USD",
                  "targetCurrency": "GBP",
                  "description": "Settlement failure test",
                  "simulateFailureStep": "COMPLETE_SETTLEMENT"
                }
                """.formatted(src, dst);

        HttpResponse<String> compResp = httpPost("/api/v1/sagas/cross-border", compBody, "idem-comp-" + UUID.randomUUID(), corrComp, traceHappy);
        assertThat(compResp.statusCode()).isEqualTo(201);
        JsonNode compJson = jsonMapper.readTree(compResp.body());
        UUID compSagaId = UUID.fromString(compJson.get("id").asText());
        assertThat(compJson.get("status").asText()).isEqualTo("COMPENSATED");
        assertThat(compJson.get("ledgerRefundRef").asText()).isNotBlank();

        assertThat(sagaRepository.findById(compSagaId)).isPresent();
        var compLogs = stepLogRepository.findBySagaIdOrderByExecutedAtAsc(compSagaId);
        assertThat(compLogs).extracting("stepName")
                .contains("RESERVE_FX_QUOTE", "DEBIT_SOURCE_LEDGER", "CLEAR_EXTERNAL_RAIL",
                        "CANCEL_EXTERNAL_RAIL", "REFUND_SOURCE_LEDGER", "RELEASE_FX_QUOTE");

        // REST GET + recover endpoints
        HttpResponse<String> getResp = httpGet("/api/v1/sagas/" + compSagaId);
        assertThat(getResp.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(getResp.body()).get("status").asText()).isEqualTo("COMPENSATED");

        HttpResponse<String> listResp = httpGet("/api/v1/sagas");
        assertThat(listResp.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(listResp.body()).size()).isGreaterThanOrEqualTo(2);

        HttpResponse<String> recoverResp = httpPost("/api/v1/sagas/" + compSagaId + "/recover", "", "idem-rec-" + UUID.randomUUID(), corrComp, traceHappy);
        assertThat(recoverResp.statusCode()).isEqualTo(200);

        // Kafka saga.events.v1 verification
        List<ConsumerRecord<String, String>> events = consumeSagaEvents(Duration.ofSeconds(15), 2);
        assertThat(events).anySatisfy(record -> {
            JsonNode json = jsonMapper.readTree(record.value());
            assertThat(json.get("eventType").asText()).isEqualTo("SAGA_COMPLETED");
            assertThat(json.get("sagaId").asText()).isEqualTo(happySagaId.toString());
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(corrHappy);
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.TRACEPARENT).value(), StandardCharsets.UTF_8))
                    .isEqualTo(traceHappy);
        });
        assertThat(events).anySatisfy(record -> {
            JsonNode json = jsonMapper.readTree(record.value());
            assertThat(json.get("eventType").asText()).isEqualTo("SAGA_COMPENSATED");
            assertThat(json.get("sagaId").asText()).isEqualTo(compSagaId.toString());
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(corrComp);
        });
    }

    private HttpResponse<String> httpGet(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> httpPost(String path, String jsonBody, String idemKey, String corrId, String traceParent) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header(CorrelationHeaders.IDEMPOTENCY_KEY, idemKey)
                .header(CorrelationHeaders.CORRELATION_ID, corrId)
                .header(CorrelationHeaders.TRACEPARENT, traceParent)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private List<ConsumerRecord<String, String>> consumeSagaEvents(Duration timeout, int expectedCount) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "saga-event-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("saga.events.v1"));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline && collected.size() < expectedCount) {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(300));
                batch.forEach(collected::add);
            }
        }
        return collected;
    }
}
