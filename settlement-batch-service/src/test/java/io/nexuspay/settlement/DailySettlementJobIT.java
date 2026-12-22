package io.nexuspay.settlement;

import io.nexuspay.settlement.api.SettlementBatchResponse;
import io.nexuspay.settlement.api.SettlementExecutionResponse;
import io.nexuspay.settlement.api.SettlementRunRequest;
import io.nexuspay.settlement.domain.SettlementBatch;
import io.nexuspay.settlement.domain.SettlementBatchRepository;
import io.nexuspay.settlement.domain.SettlementItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "nexuspay.settlement.chunk-size=2",
                "nexuspay.settlement.skip-limit=10",
                "nexuspay.settlement.retry-limit=3",
                "nexuspay.settlement.currency=USD",
                "nexuspay.settlement.daily-limit-amount=5000.00",
                "nexuspay.settlement.schedule.enabled=false"
        }
)
@Testcontainers(disabledWithoutDocker = false)
class DailySettlementJobIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SettlementBatchRepository batchRepository;

    @Autowired
    private SettlementItemRepository itemRepository;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = RestClient.create("http://localhost:" + port);
        jdbcTemplate.execute("DELETE FROM settlement_items");
        jdbcTemplate.execute("DELETE FROM settlement_batches");
        jdbcTemplate.execute("DELETE FROM pending_settlement_transfers");
    }

    @Test
    void runsChunkedSettlementJobSkipsInvalidItemsAndExposesRestEndpoints() {
        LocalDate settlementDate = LocalDate.of(2026, 12, 22);

        // 5 valid transfers across multiple chunks (chunk-size=2)
        insertTransfer("REF-VALID-1", new BigDecimal("100.25"), "USD", settlementDate, "COMPLETED");
        insertTransfer("REF-VALID-2", new BigDecimal("250.50"), "USD", settlementDate, "COMPLETED");
        insertTransfer("REF-VALID-3", new BigDecimal("99.25"), "USD", settlementDate, "COMPLETED");
        insertTransfer("REF-VALID-4", new BigDecimal("500.00"), "USD", settlementDate, "COMPLETED");
        insertTransfer("REF-VALID-5", new BigDecimal("50.00"), "USD", settlementDate, "COMPLETED");

        // 3 invalid transfers that MUST be skipped without failing the job
        insertTransfer("REF-BAD-NEG", new BigDecimal("-25.00"), "USD", settlementDate, "COMPLETED");
        insertTransfer("REF-BAD-CCY", new BigDecimal("75.00"), "EUR", settlementDate, "COMPLETED");
        insertTransfer("REF-BAD-LIM", new BigDecimal("9999.00"), "USD", settlementDate, "COMPLETED");

        // 1 transfer from another date that MUST NOT be touched
        LocalDate otherDate = settlementDate.plusDays(1);
        insertTransfer("REF-NEXT-DAY", new BigDecimal("333.33"), "USD", otherDate, "COMPLETED");

        // Trigger job via REST endpoint
        ResponseEntity<SettlementExecutionResponse> runResponse = restClient.post()
                .uri("/api/v1/settlements/run")
                .body(new SettlementRunRequest(settlementDate))
                .retrieve()
                .toEntity(SettlementExecutionResponse.class);

        assertThat(runResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        SettlementExecutionResponse execution = runResponse.getBody();
        assertThat(execution).isNotNull();
        assertThat(execution.status()).isEqualTo("COMPLETED");
        assertThat(execution.readCount()).isEqualTo(8);
        assertThat(execution.writeCount()).isEqualTo(5);
        assertThat(execution.skipCount()).isEqualTo(3);

        // Verify GET execution by id
        SettlementExecutionResponse fetched = restClient.get()
                .uri("/api/v1/settlements/executions/{id}", execution.executionId())
                .retrieve()
                .body(SettlementExecutionResponse.class);
        assertThat(fetched).isNotNull();
        assertThat(fetched.executionId()).isEqualTo(execution.executionId());
        assertThat(fetched.status()).isEqualTo("COMPLETED");

        // Verify settled items & batch summary
        List<SettlementBatch> batches = batchRepository.findBySettlementDateOrderByCreatedAtDesc(settlementDate);
        assertThat(batches).hasSize(1);
        SettlementBatch batch = batches.get(0);
        assertThat(batch.getItemCount()).isEqualTo(5);
        assertThat(batch.getTotalAmount()).isEqualByComparingTo("1000.00");
        assertThat(batch.getSkippedCount()).isEqualTo(3);
        assertThat(batch.getStatus()).isEqualTo("COMPLETED");
        assertThat(itemRepository.count()).isEqualTo(5);

        // Verify source statuses in DB
        Integer settledCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pending_settlement_transfers WHERE settlement_date = ? AND status = 'SETTLED'",
                Integer.class, settlementDate);
        assertThat(settledCount).isEqualTo(5);

        Integer otherDatePending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pending_settlement_transfers WHERE settlement_date = ? AND status = 'COMPLETED'",
                Integer.class, otherDate);
        assertThat(otherDatePending).isEqualTo(1);

        // Verify GET /api/v1/settlements/batches
        List<SettlementBatchResponse> batchResponses = restClient.get()
                .uri("/api/v1/settlements/batches?settlementDate={date}", settlementDate)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        assertThat(batchResponses).hasSize(1);
        assertThat(batchResponses.get(0).totalAmount()).isEqualByComparingTo("1000.00");

        // Re-run for the next date — proves distinct date runs independently
        SettlementExecutionResponse nextExecution = restClient.post()
                .uri("/api/v1/settlements/run")
                .body(new SettlementRunRequest(otherDate))
                .retrieve()
                .body(SettlementExecutionResponse.class);
        assertThat(nextExecution).isNotNull();
        assertThat(nextExecution.status()).isEqualTo("COMPLETED");
        assertThat(nextExecution.executionId()).isNotEqualTo(execution.executionId());
        assertThat(nextExecution.writeCount()).isEqualTo(1);
        assertThat(nextExecution.skipCount()).isEqualTo(0);

        List<SettlementBatch> nextBatches = batchRepository.findBySettlementDateOrderByCreatedAtDesc(otherDate);
        assertThat(nextBatches).hasSize(1);
        assertThat(nextBatches.get(0).getTotalAmount()).isEqualByComparingTo("333.33");
    }

    @Test
    void returnsNotFoundProblemDetailForUnknownExecutionId() {
        ResponseEntity<String> response = restClient.get()
                .uri("/api/v1/settlements/executions/{id}", 999999L)
                .retrieve()
                .onStatus(status -> status.value() == 404, (req, res) -> {
                })
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("resource-not-found");
    }

    @Test
    void exposesPrometheusMetricsForSettlementJob() {
        LocalDate date = LocalDate.of(2026, 12, 24);
        insertTransfer("REF-METRIC-1", new BigDecimal("42.00"), "USD", date, "COMPLETED");

        restClient.post()
                .uri("/api/v1/settlements/run")
                .body(new SettlementRunRequest(date))
                .retrieve()
                .toBodilessEntity();

        String prometheus = restClient.get()
                .uri("/actuator/prometheus")
                .retrieve()
                .body(String.class);

        assertThat(prometheus).contains("nexuspay_settlement_jobs_completed_total");
        assertThat(prometheus).contains("nexuspay_settlement_items_settled_total");
    }

    private void insertTransfer(String ref, BigDecimal amount, String currency, LocalDate date, String status) {
        jdbcTemplate.update(
                """
                INSERT INTO pending_settlement_transfers
                    (id, transfer_reference, source_account_id, destination_account_id, amount, currency, settlement_date, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                ref,
                UUID.randomUUID(),
                UUID.randomUUID(),
                amount,
                currency,
                date,
                status
        );
    }
}
