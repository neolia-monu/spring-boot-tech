package io.nexuspay.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.GatewayFilterSpec;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration
public class GatewayRoutesConfig {

    private static final Set<String> RETRY_OR_FAILURE_STATUSES = Set.of("500", "502", "503", "504");

    @Bean
    public RouteLocator nexusPayRoutes(
            RouteLocatorBuilder builder,
            GatewayProperties properties,
            RedisRateLimiter redisRateLimiter,
            KeyResolver userOrIpKeyResolver
    ) {
        GatewayProperties.Routes routes = properties.getRoutes();
        boolean rateLimitEnabled = properties.getRateLimit().isEnabled();

        return builder.routes()
                .route("auth-jwks", r -> r
                        .path("/.well-known/jwks.json", "/oauth2/**")
                        .filters(f -> f.circuitBreaker(cb -> cb
                                .setName("authCb")
                                .setFallbackUri("forward:/fallback/auth")
                                .setStatusCodes(RETRY_OR_FAILURE_STATUSES)))
                        .uri(routes.getAuthUri()))
                .route("auth-service", r -> r
                        .path("/api/v1/auth/**")
                        .filters(f -> applyEdgeFilters(f, "authCb", "/fallback/auth",
                                rateLimitEnabled, redisRateLimiter, userOrIpKeyResolver))
                        .uri(routes.getAuthUri()))
                .route("ledger-service", r -> r
                        .path("/api/v1/ledger/**")
                        .filters(f -> applyEdgeFilters(f, "ledgerCb", "/fallback/ledger",
                                rateLimitEnabled, redisRateLimiter, userOrIpKeyResolver))
                        .uri(routes.getLedgerUri()))
                .route("account-query-service", r -> r
                        .path("/api/v1/accounts/**")
                        .filters(f -> applyEdgeFilters(f, "accountsCb", "/fallback/accounts",
                                rateLimitEnabled, redisRateLimiter, userOrIpKeyResolver))
                        .uri(routes.getAccountsUri()))
                .route("settlement-batch-service", r -> r
                        .path("/api/v1/settlements/**")
                        .filters(f -> applyEdgeFilters(f, "settlementsCb", "/fallback/settlements",
                                rateLimitEnabled, redisRateLimiter, userOrIpKeyResolver))
                        .uri(routes.getSettlementsUri()))
                .build();
    }

    private static GatewayFilterSpec applyEdgeFilters(
            GatewayFilterSpec spec,
            String circuitBreakerName,
            String fallbackUri,
            boolean rateLimitEnabled,
            RedisRateLimiter redisRateLimiter,
            KeyResolver keyResolver
    ) {
        if (rateLimitEnabled) {
            spec.requestRateLimiter(rl -> rl
                    .setRateLimiter(redisRateLimiter)
                    .setKeyResolver(keyResolver));
        }
        return spec.circuitBreaker(cb -> cb
                .setName(circuitBreakerName)
                .setFallbackUri("forward:" + fallbackUri)
                .setStatusCodes(RETRY_OR_FAILURE_STATUSES));
    }
}
