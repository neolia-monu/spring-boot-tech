package io.nexuspay.common.event;

import io.nexuspay.common.idempotency.IdempotencyRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxAndIdempotencyContractTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void serializesAndDeserializesOutboxEventWithJackson3() {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-22T12:00:00Z");
        OutboxEvent original = OutboxEvent.pending(
                eventId,
                "LedgerAccount",
                "acct-1001",
                "TransferPosted",
                "{\"amount\":\"250.00\",\"currency\":\"USD\"}",
                "corr-99",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                now
        );

        String json = objectMapper.writeValueAsString(original);
        assertThat(json)
                .contains("\"event_id\"")
                .contains("\"aggregate_type\":\"LedgerAccount\"")
                .contains("\"status\":\"PENDING\"");

        OutboxEvent restored = objectMapper.readValue(json, OutboxEvent.class);
        assertThat(restored).isEqualTo(original);
    }

    @Test
    void exposesCanonicalKafkaTopicNames() {
        assertThat(Topics.LEDGER_EVENTS_V1).isEqualTo("ledger.events.v1");
        assertThat(Topics.LEDGER_EVENTS_V1_DLQ).isEqualTo("ledger.events.v1.dlq");
    }

    @Test
    void serializesIdempotencyRecordAndChecksExpiration() {
        Instant created = Instant.parse("2026-12-22T12:00:00Z");
        Instant expires = created.plusSeconds(3600);
        IdempotencyRecord record = new IdempotencyRecord(
                "idem-abc",
                "sha256:deadbeef",
                201,
                "{\"transferId\":\"tx-1\"}",
                created,
                expires
        );

        assertThat(record.isExpiredAt(created.plusSeconds(1800))).isFalse();
        assertThat(record.isExpiredAt(created.plusSeconds(3601))).isTrue();

        String json = objectMapper.writeValueAsString(record);
        IdempotencyRecord restored = objectMapper.readValue(json, IdempotencyRecord.class);
        assertThat(restored).isEqualTo(record);
    }
}
