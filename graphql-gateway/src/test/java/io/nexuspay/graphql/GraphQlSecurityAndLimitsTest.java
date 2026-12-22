package io.nexuspay.graphql;

import io.nexuspay.graphql.client.AccountQueryClient;
import io.nexuspay.graphql.client.LedgerClient;
import io.nexuspay.graphql.client.SettlementClient;
import io.nexuspay.graphql.model.AccountView;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "nexuspay.graphql.security.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GraphQlSecurityAndLimitsTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private AccountQueryClient accountQueryClient;

    @MockitoBean
    private LedgerClient ledgerClient;

    @MockitoBean
    private SettlementClient settlementClient;

    @Test
    void unauthenticatedGraphQlRequestReturns401() throws Exception {
        String body = """
                {"query":"{ _service { sdl } }"}
                """;

        mockMvc.perform(post("/graphql")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions performAuthenticatedGraphQl(String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/graphql")
                        .with(jwt().jwt(j -> j.subject("user-1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        if (result.getRequest().isAsyncStarted()) {
            return mockMvc.perform(asyncDispatch(result));
        }
        return mockMvc.perform(post("/graphql")
                        .with(jwt().jwt(j -> j.subject("user-1")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    @Test
    void authenticatedGraphQlRequestWithJwtReturns200() throws Exception {
        when(accountQueryClient.getAccount(ACCOUNT_ID)).thenReturn(new AccountView(
                ACCOUNT_ID.toString(),
                "ACC-SEC",
                "Alice",
                "USD",
                "500.0000",
                "ACTIVE",
                1L,
                "2026-12-22T10:00:00Z",
                false,
                "CACHE_HIT",
                "redis-cache"
        ));

        String body = """
                {"query":"{ account(id: \\"%s\\") { id accountNumber } }"}
                """.formatted(ACCOUNT_ID);

        performAuthenticatedGraphQl(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.accountNumber").value("ACC-SEC"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void queryExceedingMaxDepthOf6IsRejected() throws Exception {
        String deepQuery = """
                {
                  "query": "query { transfer(id: \\"33333333-3333-3333-3333-333333333333\\") { sourceAccount { recentTransfers { transfer { destinationAccount { recentTransfers { transfer { id } } } } } } } }"
                }
                """;

        performAuthenticatedGraphQl(deepQuery)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].message", containsString("depth")));
    }

    @Test
    void queryExceedingMaxComplexityOf50IsRejected() throws Exception {
        StringBuilder fields = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            fields.append("b").append(i).append(": id ");
        }
        String complexQuery = """
                {"query":"query { settlementBatches { %s} }"}
                """.formatted(fields);

        performAuthenticatedGraphQl(complexQuery)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].message", containsString("complexity")));
    }
}
