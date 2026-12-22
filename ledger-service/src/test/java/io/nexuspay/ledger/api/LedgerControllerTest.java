package io.nexuspay.ledger.api;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.ledger.api.dto.AccountResponse;
import io.nexuspay.ledger.api.dto.TransferResult;
import io.nexuspay.ledger.service.LedgerService;
import io.nexuspay.ledger.service.LedgerTransferFacade;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LedgerController.class)
@Import({GlobalExceptionHandler.class, CorrelationIdFilter.class})
class LedgerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LedgerService ledgerService;

    @MockitoBean
    private LedgerTransferFacade transferFacade;

    @Test
    void createAccountReturnsCreatedWithCpHeaderAndCorrelationId() throws Exception {
        UUID id = UUID.randomUUID();
        AccountResponse response = new AccountResponse(
                id, "ACC-9001", "Alice", "USD", new BigDecimal("250.0000"),
                "ACTIVE", 0L, Instant.now(), Instant.now()
        );
        when(ledgerService.createAccount(any(), eq("corr-create"), any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/ledger/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(CorrelationHeaders.CORRELATION_ID, "corr-create")
                        .content("""
                                {
                                  "accountNumber": "ACC-9001",
                                  "ownerName": "Alice",
                                  "currency": "USD",
                                  "initialBalance": 250.00
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("CAP-Mode", "CP"))
                .andExpect(header().string(CorrelationHeaders.CORRELATION_ID, "corr-create"))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.balance").value(250.0000));
    }

    @Test
    void createTransferMissingIdempotencyKeyReturnsProblemDetail400() throws Exception {
        mockMvc.perform(post("/api/v1/ledger/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceAccountId": "%s",
                                  "destinationAccountId": "%s",
                                  "amount": 10.00,
                                  "currency": "USD",
                                  "description": "Missing key"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("bad-request"))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void createTransferOptimisticLockConflictReturnsProblemDetail409() throws Exception {
        when(transferFacade.executeTransfer(any(), eq("idem-opt"), any(), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException("AccountEntity", UUID.randomUUID()));

        mockMvc.perform(post("/api/v1/ledger/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(CorrelationHeaders.IDEMPOTENCY_KEY, "idem-opt")
                        .content("""
                                {
                                  "sourceAccountId": "%s",
                                  "destinationAccountId": "%s",
                                  "amount": 10.00,
                                  "currency": "USD",
                                  "description": "Concurrent"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("optimistic-lock-conflict"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void createTransferIdempotentReplaySetsReplayHeader() throws Exception {
        when(transferFacade.executeTransfer(any(), eq("idem-rep"), any(), any()))
                .thenReturn(new TransferResult(201, "{\"status\":\"POSTED\"}", true));

        mockMvc.perform(post("/api/v1/ledger/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(CorrelationHeaders.IDEMPOTENCY_KEY, "idem-rep")
                        .content("""
                                {
                                  "sourceAccountId": "%s",
                                  "destinationAccountId": "%s",
                                  "amount": 10.00,
                                  "currency": "USD",
                                  "description": "Replay"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().string("CAP-Mode", "CP"))
                .andExpect(jsonPath("$.status").value("POSTED"));
    }

    @Test
    void getAccountNotFoundReturnsProblemDetail404() throws Exception {
        UUID missing = UUID.randomUUID();
        when(ledgerService.getAccount(missing)).thenThrow(new ResourceNotFoundException("Account not found: " + missing));

        mockMvc.perform(get("/api/v1/ledger/accounts/{id}", missing))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("resource-not-found"));
    }
}
