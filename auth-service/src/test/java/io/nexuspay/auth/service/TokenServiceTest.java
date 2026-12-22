package io.nexuspay.auth.service;

import io.nexuspay.auth.config.AuthProperties;
import io.nexuspay.auth.security.RsaKeyProvider;
import io.nexuspay.auth.web.AuthDtos.TokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TokenServiceTest {

    private RsaKeyProvider keyProvider;
    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        AuthProperties props = new AuthProperties();
        props.setIssuerUri("http://localhost:8081");
        props.setJwtKid("test-kid-1");
        props.setAccessTokenTtl(Duration.ofMinutes(15));

        keyProvider = new RsaKeyProvider(props);
        tokenService = new TokenService(props, keyProvider.jwtEncoder(), keyProvider);
    }

    @Test
    void issuesSignedRs256JwtWithRolesAndIssuerClaims() {
        TokenResponse response = tokenService.issueToken(
                "alice",
                List.of("ROLE_ADMIN", "ROLE_TRADER"),
                "ledger:read ledger:write"
        );

        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(900L);
        assertThat(response.roles()).containsExactly("ROLE_ADMIN", "ROLE_TRADER");
        assertThat(response.accessToken()).isNotBlank();

        Jwt jwt = keyProvider.jwtDecoder().decode(response.accessToken());
        assertThat(jwt.getIssuer().toString()).isEqualTo("http://localhost:8081");
        assertThat(jwt.getSubject()).isEqualTo("alice");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ROLE_ADMIN", "ROLE_TRADER");
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("ledger:read ledger:write");
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getHeaders().get("kid")).isEqualTo("test-kid-1");
    }
}
