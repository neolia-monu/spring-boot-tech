package io.nexuspay.query.api;

import io.nexuspay.common.api.ApiConstants;
import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.api.dto.AccountStatementResponse;
import io.nexuspay.query.service.AccountQueryService;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiConstants.ACCOUNTS_PATH)
public class AccountQueryController {

    private static final String CAP_MODE_HEADER = "CAP-Mode";
    private static final String FRESHNESS_HEADER = "X-Data-Freshness";

    private final AccountQueryService accountQueryService;

    public AccountQueryController(AccountQueryService accountQueryService) {
        this.accountQueryService = accountQueryService;
    }

    @GetMapping("/{id}/balance")
    public ResponseEntity<AccountBalanceResponse> getBalance(@PathVariable("id") UUID id) {
        AccountBalanceResponse response = accountQueryService.getBalance(id);
        return ResponseEntity.ok()
                .header(CAP_MODE_HEADER, "AP")
                .header(FRESHNESS_HEADER, response.dataFreshness())
                .body(response);
    }

    @GetMapping("/{id}/statement")
    public ResponseEntity<AccountStatementResponse> getStatement(@PathVariable("id") UUID id) {
        AccountStatementResponse response = accountQueryService.getStatement(id);
        return ResponseEntity.ok()
                .header(CAP_MODE_HEADER, "AP")
                .header(FRESHNESS_HEADER, response.dataFreshness())
                .body(response);
    }

    @GetMapping("/{id}/authoritative")
    public ResponseEntity<AccountBalanceResponse> getAuthoritative(
            @PathVariable("id") UUID id,
            @RequestHeader(value = CorrelationHeaders.TRACEPARENT, required = false) String traceParent
    ) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(MDC.get("correlationId"));
        AccountBalanceResponse response = accountQueryService.getAuthoritativeBalance(id, correlationId, traceParent);
        String capMode = response.stale() ? "AP-Fallback" : "CP";
        return ResponseEntity.ok()
                .header(CAP_MODE_HEADER, capMode)
                .header(FRESHNESS_HEADER, response.dataFreshness())
                .header(CorrelationHeaders.CORRELATION_ID, correlationId)
                .body(response);
    }
}
