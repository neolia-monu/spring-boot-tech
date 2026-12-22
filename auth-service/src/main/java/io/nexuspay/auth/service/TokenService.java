package io.nexuspay.auth.service;

import io.nexuspay.auth.config.AuthProperties;
import io.nexuspay.auth.security.RsaKeyProvider;
import io.nexuspay.auth.web.AuthDtos.TokenResponse;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class TokenService {

    private final AuthProperties properties;
    private final JwtEncoder jwtEncoder;
    private final RsaKeyProvider keyProvider;

    public TokenService(AuthProperties properties, JwtEncoder jwtEncoder, RsaKeyProvider keyProvider) {
        this.properties = properties;
        this.jwtEncoder = jwtEncoder;
        this.keyProvider = keyProvider;
    }

    public TokenResponse issueToken(String subject, List<String> roles, String scope) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getAccessTokenTtl());
        String resolvedScope = (scope == null || scope.isBlank()) ? "ledger:read ledger:write" : scope.trim();
        List<String> resolvedRoles = roles == null ? List.of() : List.copyOf(roles);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.getIssuerUri())
                .subject(subject)
                .issuedAt(now)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .claim("roles", resolvedRoles)
                .claim("scope", resolvedScope)
                .build();

        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .keyId(keyProvider.rsaKey().getKeyID())
                .build();

        String tokenValue = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        return new TokenResponse(
                tokenValue,
                "Bearer",
                properties.getAccessTokenTtl().toSeconds(),
                resolvedScope,
                resolvedRoles
        );
    }
}
