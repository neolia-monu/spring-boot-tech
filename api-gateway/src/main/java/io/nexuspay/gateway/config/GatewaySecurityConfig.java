package io.nexuspay.gateway.config;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ApiProblemFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ObjectMapper objectMapper) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(
                                "/api/v1/auth/token",
                                "/.well-known/jwks.json",
                                "/oauth2/**",
                                "/fallback/**",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/actuator/prometheus"
                        ).permitAll()
                        .anyExchange().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint((exchange, ex) ->
                                writeProblem(exchange, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication required"))
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((exchange, authEx) ->
                                writeProblem(exchange, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((exchange, accessEx) ->
                                writeProblem(exchange, objectMapper, HttpStatus.FORBIDDEN, "Access denied"))
                )
                .build();
    }

    private static Mono<Void> writeProblem(
            ServerWebExchange exchange,
            ObjectMapper objectMapper,
            HttpStatus status,
            String detail
    ) {
        String correlationId = CorrelationHeaders.resolveOrGenerate(
                exchange.getRequest().getHeaders().getFirst(CorrelationHeaders.CORRELATION_ID)
        );
        ProblemDetail problem = ApiProblemFactory.of(
                status,
                status == HttpStatus.UNAUTHORIZED ? "unauthorized" : "forbidden",
                status.getReasonPhrase(),
                detail,
                URI.create(exchange.getRequest().getPath().value()),
                correlationId
        );
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        response.getHeaders().set(CorrelationHeaders.CORRELATION_ID, correlationId);
        response.getHeaders().set("X-API-Version", "v1");
        byte[] bytes = objectMapper.writeValueAsBytes(problem);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }
}
