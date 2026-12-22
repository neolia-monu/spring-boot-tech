package io.nexuspay.query.api;

import io.nexuspay.common.error.ResourceNotFoundException;
import io.nexuspay.query.api.dto.AccountBalanceResponse;
import io.nexuspay.query.service.AccountQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountQueryController.class)
@Import({GlobalExceptionHandler.class, CorrelationIdFilter.class})
class AccountQueryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountQueryService accountQueryService;

    @Test
    void getBalanceReturnsApHeadersAndFreshnessMetadata() throws Exception {
        UUID id = UUID.randomUUID();
        AccountBalanceResponse response = new AccountBalanceResponse(
                id, "ACC-10", "Alice", "USD", new BigDecimal("500.0000"),
                "ACTIVE", 1L, Instant.now(), false, "CACHE_HIT", "redis-cache"
        );
        when(accountQueryService.getBalance(id)).thenReturn(response);

        mockMvc.perform(get("/api/v1/accounts/{id}/balance", id))
                .andExpect(status().isOk())
                .andExpect(header().string("CAP-Mode", "AP"))
                .andExpect(header().string("X-Data-Freshness", "CACHE_HIT"))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.source").value("redis-cache"));
    }

    @Test
    void getAuthoritativeReturnsApFallbackHeaderWhenStale() throws Exception {
        UUID id = UUID.randomUUID();
        AccountBalanceResponse staleResponse = new AccountBalanceResponse(
                id, "ACC-11", "Bob", "USD", new BigDecimal("200.0000"),
                "ACTIVE", 2L, Instant.now(), true, "STALE_PROJECTION_FALLBACK", "redis-cache-stale"
        );
        when(accountQueryService.getAuthoritativeBalance(eq(id), any(), any())).thenReturn(staleResponse);

        mockMvc.perform(get("/api/v1/accounts/{id}/authoritative", id))
                .andExpect(status().isOk())
                .andExpect(header().string("CAP-Mode", "AP-Fallback"))
                .andExpect(header().string("X-Data-Freshness", "STALE_PROJECTION_FALLBACK"))
                .andExpect(jsonPath("$.stale").value(true));
    }

    @Test
    void getBalanceReturnsProblemDetail404WhenMissing() throws Exception {
        UUID missing = UUID.randomUUID();
        when(accountQueryService.getBalance(missing)).thenThrow(new ResourceNotFoundException("Not found"));

        mockMvc.perform(get("/api/v1/accounts/{id}/balance", missing))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("resource-not-found"));
    }
}
