package io.nexuspay.status.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.cloud.consul.enabled=false",
        "spring.cloud.consul.discovery.enabled=false",
        "management.otlp.tracing.export.enabled=false",
        "nexuspay.monitor.polling-enabled=false",
        "nexuspay.monitor.security.username=ops",
        "nexuspay.monitor.security.password=nexuspay-ops-dev",
        "nexuspay.monitor.security.api-key=test-internal-key-123"
})
@AutoConfigureMockMvc
class InternalSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unauthenticatedRequestsToInternalApiAndUiReturn401WithInternalHeaders() throws Exception {
        mockMvc.perform(get("/internal/api/v1/status/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"))
                .andExpect(header().exists("WWW-Authenticate"));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"));
    }

    @Test
    void validBasicAuthGrantsAccessWithInternalHeaders() throws Exception {
        mockMvc.perform(get("/internal/api/v1/status/summary")
                        .with(httpBasic("ops", "nexuspay-ops-dev")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"))
                .andExpect(jsonPath("$.totalServices").value(10));

        mockMvc.perform(get("/index.html")
                        .with(httpBasic("ops", "nexuspay-ops-dev")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"));
    }

    @Test
    void validInternalApiKeyGrantsAccessAndInvalidKeyReturns401() throws Exception {
        mockMvc.perform(get("/internal/api/v1/status/summary")
                        .header("X-Internal-Monitor-Key", "test-internal-key-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"))
                .andExpect(jsonPath("$.totalServices").value(10));

        mockMvc.perform(get("/internal/api/v1/status/summary")
                        .header("X-Internal-Monitor-Key", "wrong-key"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"));
    }

    @Test
    void actuatorHealthAndPrometheusArePermittedForClusterScraping() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"))
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("X-Internal-Service", "true"));
    }
}
