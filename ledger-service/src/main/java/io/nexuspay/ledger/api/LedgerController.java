package io.nexuspay.ledger.api;

import io.nexuspay.common.api.ApiConstants;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.ledger.api.dto.AccountResponse;
import io.nexuspay.ledger.api.dto.CreateAccountRequest;
import io.nexuspay.ledger.api.dto.TransferRequest;
import io.nexuspay.ledger.api.dto.TransferResponse;
import io.nexuspay.ledger.api.dto.TransferResult;
import io.nexuspay.ledger.service.LedgerService;
import io.nexuspay.ledger.service.LedgerTransferFacade;
import jakarta.validation.Valid;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiConstants.LEDGER_PATH)
public class LedgerController {

    private static final String CAP_MODE_HEADER = "CAP-Mode";
    private static final String CAP_MODE_CP = "CP";
    private static final String IDEMPOTENT_REPLAY_HEADER = "X-Idempotent-Replay";

    private final LedgerService ledgerService;
    private final LedgerTransferFacade transferFacade;

    public LedgerController(LedgerService ledgerService, LedgerTransferFacade transferFacade) {
        this.ledgerService = ledgerService;
        this.transferFacade = transferFacade;
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            @RequestHeader(value = CorrelationHeaders.TRACEPARENT, required = false) String traceParent
    ) {
        String correlationId = resolveCorrelationId();
        AccountResponse created = ledgerService.createAccount(request, correlationId, traceParent);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(CAP_MODE_HEADER, CAP_MODE_CP)
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .body(created);
    }

    @GetMapping("/accounts/{id}")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable("id") UUID id) {
        AccountResponse account = ledgerService.getAccount(id);
        return ResponseEntity.ok()
                .header(CAP_MODE_HEADER, CAP_MODE_CP)
                .body(account);
    }

    @PostMapping(value = "/transfers", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> executeTransfer(
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(CorrelationHeaders.IDEMPOTENCY_KEY) String idempotencyKey,
            @RequestHeader(value = CorrelationHeaders.TRACEPARENT, required = false) String traceParent
    ) {
        String correlationId = resolveCorrelationId();
        TransferResult result = transferFacade.executeTransfer(request, idempotencyKey, correlationId, traceParent);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(CAP_MODE_HEADER, CAP_MODE_CP);
        headers.set(CorrelationHeaders.CORRELATION_ID, correlationId);
        if (result.replayed()) {
            headers.set(IDEMPOTENT_REPLAY_HEADER, "true");
        }
        return ResponseEntity.status(result.responseStatus()).headers(headers).body(result.rawResponseBody());
    }

    @GetMapping("/transfers/{id}")
    public ResponseEntity<TransferResponse> getTransfer(@PathVariable("id") UUID id) {
        TransferResponse transfer = ledgerService.getTransfer(id);
        return ResponseEntity.ok()
                .header(CAP_MODE_HEADER, CAP_MODE_CP)
                .body(transfer);
    }

    private String resolveCorrelationId() {
        return CorrelationHeaders.resolveOrGenerate(MDC.get("correlationId"));
    }
}
