package io.nexuspay.auth.web;

import java.time.Instant;
import java.util.List;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record TokenRequest(
            String grantType,
            String username,
            String password,
            String clientId,
            String clientSecret,
            String scope
    ) {
    }

    public record TokenResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            String scope,
            List<String> roles
    ) {
    }

    public record UserProfileResponse(
            String username,
            List<String> roles,
            String scope,
            String issuer,
            Instant expiresAt
    ) {
    }
}
