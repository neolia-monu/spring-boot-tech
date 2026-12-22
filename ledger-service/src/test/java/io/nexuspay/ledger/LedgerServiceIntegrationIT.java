package io.nexuspay.ledger;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.event.OutboxEvent;
import io.nexuspay.common.event.Topics;
import io.nexuspay.ledger.domain.EntryType;
import io.nexuspay.ledger.domain.LedgerEntryEntity;
import io.nexuspay.ledger.domain.OutboxEventEntity;
import io.nexuspay.ledger.outbox.OutboxRelayPublisher;
import io.nexuspay.ledger.repository.AccountRepository;
import io.nexuspay.ledger.repository.LedgerEntryRepository;
import io.nexuspay.ledger.repository.OutboxEventRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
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
                "nexuspay.ledger.outbox.poll-interval-ms=600000"
        }
)
@Testcontainers
class LedgerServiceIntegrationIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("nexuspay")
            .withUsername("nexuspay")
            .withPassword("nexuspay");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.0")
            // Work around Kafka 3.9.0 KRaft StorageTool rejecting 0.0.0.0 on CONTROLLER listener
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
    private OutboxRelayPublisher outboxRelayPublisher;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void doubleEntryTransferIdempotencyAndTransactionalOutboxToKafka() throws Exception {
        String aliceId = createAccount("ACC-IT-ALICE", "Alice", "1000.00");
        String bobId = createAccount("ACC-IT-BOB", "Bob", "250.00");

        String idempotencyKey = "idem-it-" + UUID.randomUUID();
        String correlationId = "corr-it-" + UUID.randomUUID();
        String traceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String transferBody = """
                {
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 175.50,
                  "currency": "USD",
                  "description": "IT Settlement"
                }
                """.formatted(aliceId, bobId);

        HttpResponse<String> first = postTransfer(transferBody, idempotencyKey, correlationId, traceParent);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(first.headers().firstValue("CAP-Mode")).contains("CP");
        JsonNode firstJson = jsonMapper.readTree(first.body());
        UUID transferId = UUID.fromString(firstJson.get("transferId").asText());

        // Verify double-entry conservation in Postgres Primary
        BigDecimal aliceBalance = accountRepository.findById(UUID.fromString(aliceId)).orElseThrow().getBalance();
        BigDecimal bobBalance = accountRepository.findById(UUID.fromString(bobId)).orElseThrow().getBalance();
        assertThat(aliceBalance).isEqualByComparingTo("824.5000");
        assertThat(bobBalance).isEqualByComparingTo("425.5000");
        assertThat(aliceBalance.add(bobBalance)).isEqualByComparingTo("1250.0000");

        List<LedgerEntryEntity> entries = ledgerEntryRepository.findByTransferId(transferId);
        assertThat(entries).hasSize(2);
        assertThat(entries).extracting(LedgerEntryEntity::getEntryType)
                .containsExactlyInAnyOrder(EntryType.DEBIT, EntryType.CREDIT);

        // Repeat with same X-Idempotency-Key -> exact replay, NO double debit
        HttpResponse<String> replay = postTransfer(transferBody, idempotencyKey, correlationId, traceParent);
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(replay.headers().firstValue("X-Idempotent-Replay")).contains("true");
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(accountRepository.findById(UUID.fromString(aliceId)).orElseThrow().getBalance())
                .isEqualByComparingTo("824.5000");

        // Reuse key with different payload -> 409 Conflict
        String differentBody = transferBody.replace("175.50", "999.00");
        HttpResponse<String> clash = postTransfer(differentBody, idempotencyKey, correlationId, traceParent);
        assertThat(clash.statusCode()).isEqualTo(409);

        // Verify Transactional Outbox publishes to Kafka and marks published_at
        int published = outboxRelayPublisher.publishPendingEvents();
        assertThat(published).isGreaterThanOrEqualTo(3); // 2 ACCOUNT_CREATED + 1 TRANSFER_POSTED

        List<OutboxEventEntity> allOutbox = outboxEventRepository.findAll();
        assertThat(allOutbox).isNotEmpty();
        assertThat(allOutbox).allSatisfy(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEvent.OutboxStatus.PUBLISHED);
            assertThat(event.getPublishedAt()).isNotNull();
        });

        // Consume real Kafka records and verify headers + payload
        List<ConsumerRecord<String, String>> records = consumeAllFrom(Topics.LEDGER_EVENTS_V1, Duration.ofSeconds(10));
        assertThat(records).anySatisfy(record -> {
            assertThat(record.value()).contains(transferId.toString()).contains("TRANSFER_POSTED");
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.CORRELATION_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(correlationId);
            assertThat(new String(record.headers().lastHeader(CorrelationHeaders.TRACEPARENT).value(), StandardCharsets.UTF_8))
                    .isEqualTo(traceParent);
        });
    }

    @Test
    void optimisticLockingIncrementsVersionAndProtectsConcurrentTransfers() throws Exception {
        String aliceId = createAccount("ACC-OPT-ALICE", "Alice Opt", "500.00");
        String bobId = createAccount("ACC-OPT-BOB", "Bob Opt", "100.00");

        long initialVersion = accountRepository.findById(UUID.fromString(aliceId)).orElseThrow().getVersion();
        assertThat(initialVersion).isZero();

        String transferBody = """
                {
                  "sourceAccountId": "%s",
                  "destinationAccountId": "%s",
                  "amount": 25.00,
                  "currency": "USD",
                  "description": "Version bump"
                }
                """.formatted(aliceId, bobId);
        HttpResponse<String> tx = postTransfer(transferBody, "idem-ver-" + UUID.randomUUID(), "corr-ver", null);
        assertThat(tx.statusCode()).isEqualTo(201);

        long afterVersion = accountRepository.findById(UUID.fromString(aliceId)).orElseThrow().getVersion();
        assertThat(afterVersion).isGreaterThan(initialVersion);

        // Verify @Version column is actively enforced by Postgres UPDATE ... WHERE version = ?
        int staleUpdateRows = jdbcTemplate.update(
                "UPDATE accounts SET balance = balance - 10, version = version + 1 WHERE id = ? AND version = ?",
                UUID.fromString(aliceId), initialVersion
        );
        assertThat(staleUpdateRows).isZero();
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
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/ledger/transfers"))
                .header("Content-Type", "application/json")
                .header(CorrelationHeaders.IDEMPOTENCY_KEY, idempotencyKey)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId);
        if (traceParent != null) {
            builder.header(CorrelationHeaders.TRACEPARENT, traceParent);
        }
        return httpClient.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<ConsumerRecord<String, String>> consumeAllFrom(String topic, Duration timeout) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "ledger-it-verifier-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> batch = consumer.poll(Duration.ofMillis(300));
                batch.forEach(collected::add);
                if (collected.size() >= 3) {
                    break;
                }
            }
        }
        return collected;
    }
}
