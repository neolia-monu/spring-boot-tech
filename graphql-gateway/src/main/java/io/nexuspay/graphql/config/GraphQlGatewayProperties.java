package io.nexuspay.graphql.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "nexuspay.graphql")
public record GraphQlGatewayProperties(
        Security security,
        Limits limits,
        Services services
) {
    public GraphQlGatewayProperties {
        if (security == null) {
            security = new Security(true);
        }
        if (limits == null) {
            limits = new Limits(6, 50);
        }
        if (services == null) {
            services = new Services(
                    "http://account-query-service",
                    "http://ledger-service",
                    "http://settlement-batch-service"
            );
        }
    }

    public record Security(boolean enabled) {
    }

    public record Limits(int maxDepth, int maxComplexity) {
    }

    public record Services(
            String accountQueryUrl,
            String ledgerUrl,
            String settlementUrl
    ) {
    }
}
