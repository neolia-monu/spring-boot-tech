package io.nexuspay.query;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.Topics;
import io.nexuspay.query.repository.AccountProjectionRepository;
import io.nexuspay.query.repository.ProcessedEventRepository;
import io.nexuspay.query.repository.TransferHistoryProjectionRepository;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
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
                "spring.cloud.vault.enabled=false",
                // Point Spring Cloud LoadBalancer to a closed local port so CB fallback triggers deterministically
                "spring.cloud.discovery.client.simple.instances.ledger-service[0].uri=http://127.0.0.1:19999",
                "nexuspay.account-query.ledger-service-url=http://ledger-service",
                "resilience4j.circuitbreaker.instances.ledgerAuthoritative.minimum-number-of-calls=2",
                "resilience4j.circuitbreaker.instances.ledgerAuthoritative.sliding-window-size=4",
                "resilience4j.circuitbreaker.instances.ledgerAuthoritative.failure-rate-threshold=50"
        }
)
@Testcontainers
class AccountQueryServiceIntegrationIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("nexuspay")
            .withUsername("nexuspay")
            .withPassword("nexuspay");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.0")
            // Work around Kafka 3.9.0 KRaft StorageTool rejecting 0.0.0.0 on CONTROLLER listener
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://0.0.0.0:9092,BROKER://0.0.0.0:9093,CONTROLLER://localhost:9094");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AccountProjectionRepository accountProjectionRepository;

    @Autowired
    private TransferHistoryProjectionRepository transferHistoryRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void kafkaProjectionIdempotencyDlqRedisCacheAsideAndCircuitBreakerFallback() throws Exception {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID transferEventId = UUID.randomUUID();
        String correlationId = "corr-cqrs-" + UUID.randomUUID();

        String aliceCreated = """
                {
                  "eventId": "%s",
                  "eventType": "ACCOUNT_CREATED",
                  "accountId": "%s",
                  "accountNumber": "ACC-Q-ALICE",
                  "ownerName": "Alice",
                  "currency": "USD",
                  "balance": 1000.0000,
                  "status": "ACTIVE",
                  "version": 0,
                  "occurredAt": "2026-12-22T15:00:00Z"
                }
                """.formatted(UUID.randomUUID(), aliceId);

        String bobCreated = """
                {
                  "eventId": "%s",
                  "eventType": "ACCOUNT_CREATED",
                  "accountId": "%s",
                  "accountNumber": "ACC-Q-BOB",
                  "ownerName": "Bob",
                  "currency": "USD",
                  "balance": 200.0000,
                  "status": "ACTIVE",
                  "version": 0,
                  "occurredAt": "2026-12-22T15:00:01Z"
                }
                """.formatted(UUID.randomUUID(), bobId);

        String transferPosted = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "sourceAccountNumber": "ACC-Q-ALICE",
                  "destinationAccountNumber": "ACC-Q-BOB",
                  "sourceOwnerName": "Alice",
                  "destinationOwnerName": "Bob",
                  "sourceBalanceAfter": 750.0000,
                  "destinationBalanceAfter": 450.0000,
                  "sourceVersion": 1,
                  "destinationVersion": 1,
                  "amount": 250.0000,
                  "currency": "USD",
                  "description": "CQRS Transfer",
                  "occurredAt": "2026-12-22T15:00:02Z"
                }
                """.formatted(transferEventId, transferId, aliceId, bobId);

        publish(Topics.LEDGER_EVENTS_V1, aliceId.toString(), aliceCreated, correlationId);
        publish(Topics.LEDGER_EVENTS_V1, bobId.toString(), bobCreated, correlationId);
        publish(Topics.LEDGER_EVENTS_V1, transferId.toString(), transferPosted, correlationId);

        awaitTrue(() -> processedEventRepository.existsById(transferEventId), Duration.ofSeconds(15));
        assertThat(accountProjectionRepository.findById(aliceId).orElseThrow().getBalance())
                .isEqualByComparingTo("750.0000");
        assertThat(accountProjectionRepository.findById(bobId).orElseThrow().getBalance())
                .isEqualByComparingTo("450.0000");
        assertThat(transferHistoryRepository.findByAccountIdOrderByOccurredAtDesc(aliceId)).hasSize(1);

        // Publish duplicate event with identical eventId -> must NOT duplicate history or alter balance
        publish(Topics.LEDGER_EVENTS_V1, transferId.toString(), transferPosted, correlationId);
        Thread.sleep(1500);
        assertThat(transferHistoryRepository.findByAccountIdOrderByOccurredAtDesc(aliceId)).hasSize(1);
        assertThat(transferHistoryRepository.findByTransferId(transferId)).hasSize(2);

        // Redis cache-aside miss -> populates Redis; second read -> CACHE_HIT
        String balanceKey = "account:balance:" + aliceId;
        String statementKey = "account:statement:" + aliceId;
        redisTemplate.delete(balanceKey);

        HttpResponse<String> missResp = httpGet("/api/v1/accounts/" + aliceId + "/balance");
        assertThat(missResp.statusCode()).isEqualTo(200);
        assertThat(missResp.headers().firstValue("CAP-Mode")).contains("AP");
        assertThat(missResp.headers().firstValue("X-Data-Freshness")).contains("DB_FALLBACK_CACHED");
        assertThat(redisTemplate.hasKey(balanceKey)).isTrue();

        HttpResponse<String> hitResp = httpGet("/api/v1/accounts/" + aliceId + "/balance");
        assertThat(hitResp.statusCode()).isEqualTo(200);
        assertThat(hitResp.headers().firstValue("X-Data-Freshness")).contains("CACHE_HIT");
        JsonNode hitJson = jsonMapper.readTree(hitResp.body());
        assertThat(hitJson.get("source").asText()).isEqualTo("redis-cache");

        // Warm statement cache, then send a new transfer event -> balance cache updated & statement evicted
        HttpResponse<String> stmtResp = httpGet("/api/v1/accounts/" + aliceId + "/statement");
        assertThat(stmtResp.statusCode()).isEqualTo(200);
        assertThat(redisTemplate.hasKey(statementKey)).isTrue();

        UUID transferEventId2 = UUID.randomUUID();
        String secondTransfer = """
                {
                  "eventId": "%s",
                  "eventType": "TRANSFER_POSTED",
                  "transferId": "%s",
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "sourceAccountNumber": "ACC-Q-ALICE",
                  "destinationAccountNumber": "ACC-Q-BOB",
                  "sourceOwnerName": "Alice",
                  "destinationOwnerName": "Bob",
                  "sourceBalanceAfter": 600.0000,
                  "destinationBalanceAfter": 600.0000,
                  "sourceVersion": 2,
                  "destinationVersion": 2,
                  "amount": 150.0000,
                  "currency": "USD",
                  "description": "Cache Invalidation",
                  "occurredAt": "2026-12-22T15:00:05Z"
                }
                """.formatted(transferEventId2, UUID.randomUUID(), aliceId, bobId);
        publish(Topics.LEDGER_EVENTS_V1, aliceId.toString(), secondTransfer, correlationId);
        awaitTrue(() -> processedEventRepository.existsById(transferEventId2), Duration.ofSeconds(15));
        assertThat(redisTemplate.hasKey(statementKey)).isFalse();
        assertThat(redisTemplate.opsForValue().get(balanceKey)).contains("600.0000");

        // Poisoned payload -> routed to ledger.events.v1.dlq
        String poisonCorr = "corr-poison-" + UUID.randomUUID();
        publish(Topics.LEDGER_EVENTS_V1, "poison-key", "{bad-json-payload", poisonCorr);
        List<ConsumerRecord<String, String>> dlqRecords = consumeDlq(Duration.ofSeconds(15));
        assertThat(dlqRecords).anySatisfy(record -> {
            assertThat(record.value()).isEqualTo("{bad-json-payload");
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(poisonCorr);
            assertThat(record.headers().lastHeader("X-DLQ-Reason")).isNotNull();
        });

        // Resilience4j Circuit Breaker + Bulkhead fallback to stale cache when ledger-service is unreachable
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("ledgerAuthoritative");
        HttpResponse<String> fb1 = httpGet("/api/v1/accounts/" + aliceId + "/authoritative");
        HttpResponse<String> fb2 = httpGet("/api/v1/accounts/" + aliceId + "/authoritative");
        assertThat(fb1.statusCode()).isEqualTo(200);
        assertThat(fb1.headers().firstValue("CAP-Mode")).contains("AP-Fallback");
        JsonNode fbJson = jsonMapper.readTree(fb1.body());
        assertThat(fbJson.get("stale").asBoolean()).isTrue();
        assertThat(fbJson.get("balance").decimalValue()).isEqualByComparingTo("600.0000");
        assertThat(fb2.statusCode()).isEqualTo(200);
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    private HttpResponse<String> httpGet(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header(CorrelationHeaders.CORRELATION_ID, "corr-http-" + UUID.randomUUID())
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private void publish(String topic, String key, String value, String correlationId) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, value);
            record.headers().add(CorrelationHeaders.CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish test message", ex);
        }
    }

    private List<ConsumerRecord<String, String>> consumeDlq(Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "dlq-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(Topics.LEDGER_EVENTS_V1_DLQ));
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
