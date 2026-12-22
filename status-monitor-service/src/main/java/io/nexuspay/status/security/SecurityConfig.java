package io.nexuspay.status.security;

import io.nexuspay.common.api.CorrelationHeaders;
import io.nexuspay.common.error.ApiProblemFactory;
import io.nexuspay.status.config.MonitorProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public UserDetailsService internalOpsUserDetailsService(
            MonitorProperties properties,
            PasswordEncoder passwordEncoder
    ) {
        MonitorProperties.SecuritySettings sec = properties.getSecurity();
        UserDetails opsUser = User.builder()
                .username(sec.getUsername())
                .password(passwordEncoder.encode(sec.getPassword()))
                .roles("INTERNAL_OPS")
                .build();
        return new InMemoryUserDetailsManager(opsUser);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            MonitorProperties properties,
            ObjectMapper objectMapper
    ) throws Exception {
        InternalApiKeyAuthFilter apiKeyFilter = new InternalApiKeyAuthFilter(properties.getSecurity().getApiKey());

        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus", "/actuator/info").permitAll()
                        .requestMatchers("/", "/index.html", "/styles.css", "/app.js", "/internal/api/**").hasRole("INTERNAL_OPS")
                        .anyRequest().hasRole("INTERNAL_OPS")
                )
                .addFilterBefore(apiKeyFilter, BasicAuthenticationFilter.class)
                .httpBasic(basic -> basic.authenticationEntryPoint((req, res, ex) -> {
                    res.setHeader(InternalHeadersFilter.HEADER_ROBOTS_TAG, InternalHeadersFilter.VALUE_ROBOTS_TAG);
                    res.setHeader(InternalHeadersFilter.HEADER_INTERNAL_SERVICE, "true");
                    res.setHeader("WWW-Authenticate", "Basic realm=\"NexusPay Internal Ops\"");
                    String correlationId = CorrelationHeaders.resolveOrGenerate(req.getHeader(CorrelationHeaders.CORRELATION_ID));
                    ProblemDetail problem = ApiProblemFactory.of(
                            HttpStatus.UNAUTHORIZED,
                            "unauthorized",
                            HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                            "Internal operations authentication required (Basic auth or X-Internal-Monitor-Key)",
                            URI.create(req.getRequestURI()),
                            correlationId
                    );
                    res.setStatus(HttpStatus.UNAUTHORIZED.value());
                    res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                    objectMapper.writeValue(res.getOutputStream(), problem);
                }))
                .exceptionHandling(ex -> ex
                        .accessDeniedHandler((req, res, accessEx) -> {
                            res.setHeader(InternalHeadersFilter.HEADER_ROBOTS_TAG, InternalHeadersFilter.VALUE_ROBOTS_TAG);
                            res.setHeader(InternalHeadersFilter.HEADER_INTERNAL_SERVICE, "true");
                            String correlationId = CorrelationHeaders.resolveOrGenerate(req.getHeader(CorrelationHeaders.CORRELATION_ID));
                            ProblemDetail problem = ApiProblemFactory.of(
                                    HttpStatus.FORBIDDEN,
                                    "forbidden",
                                    HttpStatus.FORBIDDEN.getReasonPhrase(),
                                    "ROLE_INTERNAL_OPS required",
                                    URI.create(req.getRequestURI()),
                                    correlationId
                            );
                            res.setStatus(HttpStatus.FORBIDDEN.value());
                            res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            objectMapper.writeValue(res.getOutputStream(), problem);
                        })
                );

        return http.build();
    }
}
