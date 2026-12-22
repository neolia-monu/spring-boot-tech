package io.nexuspay.query.grpc;

import io.nexuspay.grpc.ledger.v1.CheckSufficientFundsResponse;
import io.nexuspay.grpc.ledger.v1.GetAccountBalanceResponse;
import io.nexuspay.grpc.ledger.v1.GetTransferStatusResponse;
import io.nexuspay.query.api.dto.LedgerAccountSnapshot;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GrpcTransportSmokeTest {

    private static final Logger log = LoggerFactory.getLogger(GrpcTransportSmokeTest.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void protobufPayloadIsSmallerThanEquivalentJsonAndRoundTripsLosslessly() throws Exception {
        UUID accountId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        Instant updatedAt = Instant.parse("2026-12-22T12:00:00Z");

        GetAccountBalanceResponse proto = GetAccountBalanceResponse.newBuilder()
                .setAccountId(accountId.toString())
                .setAccountNumber("ACC-10000001")
                .setOwnerName("Alice Example")
                .setCurrency("USD")
                .setBalance("123456.7890")
                .setStatus("ACTIVE")
                .setVersion(42L)
                .setUpdatedAt(updatedAt.toString())
                .build();

        LedgerAccountSnapshot jsonDto = new LedgerAccountSnapshot(
                accountId, "ACC-10000001", "Alice Example", "USD",
                new BigDecimal("123456.7890"), "ACTIVE", 42L, updatedAt
        );

        byte[] protoBytes = proto.toByteArray();
        byte[] jsonBytes = jsonMapper.writeValueAsBytes(jsonDto);

        GetAccountBalanceResponse decoded = GetAccountBalanceResponse.parseFrom(protoBytes);
        assertThat(decoded).isEqualTo(proto);

        double reductionPct = (1.0 - ((double) protoBytes.length / jsonBytes.length)) * 100.0;
        log.info("AccountBalance payload size: Protobuf={} bytes vs JSON={} bytes ({}% smaller)",
                protoBytes.length, jsonBytes.length, String.format("%.1f", reductionPct));
        assertThat(protoBytes.length).isLessThan(jsonBytes.length);
    }

    @Test
    void transferStatusAndSufficientFundsMessagesRoundTripCleanly() throws Exception {
        GetTransferStatusResponse transfer = GetTransferStatusResponse.newBuilder()
                .setTransferId(UUID.randomUUID().toString())
                .setSourceAccountId(UUID.randomUUID().toString())
                .setDestinationAccountId(UUID.randomUUID().toString())
                .setAmount("99.9500")
                .setCurrency("EUR")
                .setStatus("POSTED")
                .setIdempotencyKey("idem-smoke-1")
                .setCorrelationId("corr-smoke-1")
                .setCreatedAt("2026-12-22T12:00:00Z")
                .build();

        assertThat(GetTransferStatusResponse.parseFrom(transfer.toByteArray())).isEqualTo(transfer);

        CheckSufficientFundsResponse funds = CheckSufficientFundsResponse.newBuilder()
                .setAccountId(UUID.randomUUID().toString())
                .setSufficient(true)
                .setAvailableBalance("500.0000")
                .setRequestedAmount("99.9500")
                .setCurrency("EUR")
                .build();

        assertThat(CheckSufficientFundsResponse.parseFrom(funds.toByteArray())).isEqualTo(funds);
    }
}
