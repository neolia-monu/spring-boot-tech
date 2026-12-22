package io.nexuspay.graphql.config;

import io.nexuspay.common.api.CorrelationHeaders;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    @LoadBalanced
    @ConditionalOnProperty(name = "spring.cloud.loadbalancer.enabled", havingValue = "true", matchIfMissing = true)
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder().requestInterceptor(correlationInterceptor());
    }

    @Bean
    @ConditionalOnMissingBean(RestClient.Builder.class)
    public RestClient.Builder directRestClientBuilder() {
        return RestClient.builder().requestInterceptor(correlationInterceptor());
    }

    @Bean("accountQueryRestClient")
    public RestClient accountQueryRestClient(RestClient.Builder restClientBuilder, GraphQlGatewayProperties properties) {
        return restClientBuilder.clone()
                .baseUrl(properties.services().accountQueryUrl())
                .build();
    }

    @Bean("ledgerRestClient")
    public RestClient ledgerRestClient(RestClient.Builder restClientBuilder, GraphQlGatewayProperties properties) {
        return restClientBuilder.clone()
                .baseUrl(properties.services().ledgerUrl())
                .build();
    }

    @Bean("settlementRestClient")
    public RestClient settlementRestClient(RestClient.Builder restClientBuilder, GraphQlGatewayProperties properties) {
        return restClientBuilder.clone()
                .baseUrl(properties.services().settlementUrl())
                .build();
    }

    private ClientHttpRequestInterceptor correlationInterceptor() {
        return (request, body, execution) -> {
            String correlationId = MDC.get("correlationId");
            if (correlationId != null && !correlationId.isBlank()) {
                request.getHeaders().set(CorrelationHeaders.CORRELATION_ID, correlationId);
            }
            String traceParent = MDC.get("traceparent");
            if (traceParent != null && !traceParent.isBlank()) {
                request.getHeaders().set(CorrelationHeaders.TRACEPARENT, traceParent);
            }
            return execution.execute(request, body);
        };
    }
}
