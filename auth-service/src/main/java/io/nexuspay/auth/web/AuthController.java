package io.nexuspay.auth.web;

import io.nexuspay.auth.config.AuthProperties;
import io.nexuspay.auth.config.AuthProperties.ClientProperties;
import io.nexuspay.auth.security.RsaKeyProvider;
import io.nexuspay.auth.service.TokenService;
import io.nexuspay.auth.web.AuthDtos.TokenRequest;
import io.nexuspay.auth.web.AuthDtos.TokenResponse;
import io.nexuspay.auth.web.AuthDtos.UserProfileResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

@RestController
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;
    private final RsaKeyProvider keyProvider;
    private final AuthProperties properties;

    public AuthController(
            AuthenticationManager authenticationManager,
            TokenService tokenService,
            RsaKeyProvider keyProvider,
            AuthProperties properties
    ) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.keyProvider = keyProvider;
        this.properties = properties;
    }

    @PostMapping(path = "/api/v1/auth/token", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public TokenResponse token(@RequestBody TokenRequest request) {
        String grantType = (request.grantType() == null || request.grantType().isBlank())
                ? "password"
                : request.grantType().trim();

        return switch (grantType) {
            case "password" -> issuePasswordToken(request);
            case "client_credentials" -> issueClientToken(request);
            default -> throw new IllegalArgumentException("Unsupported grantType: " + grantType);
        };
    }

    @GetMapping(path = {"/.well-known/jwks.json", "/oauth2/jwks"}, produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> jwks() {
        return keyProvider.publicJwkSet().toJSONObject(true);
    }

    @GetMapping(path = "/api/v1/auth/me", produces = MediaType.APPLICATION_JSON_VALUE)
    public UserProfileResponse me(JwtAuthenticationToken authentication) {
        Jwt jwt = authentication.getToken();
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new UserProfileResponse(
                jwt.getSubject(),
                roles == null ? List.of() : roles,
                jwt.getClaimAsString("scope"),
                jwt.getIssuer() == null ? null : jwt.getIssuer().toString(),
                jwt.getExpiresAt()
        );
    }

    private TokenResponse issuePasswordToken(TokenRequest request) {
        if (isBlank(request.username()) || isBlank(request.password())) {
            throw new IllegalArgumentException("username and password are required for password grant");
        }
        Authentication authenticated = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username().trim(), request.password())
        );
        List<String> roles = authenticated.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .distinct()
                .toList();
        return tokenService.issueToken(authenticated.getName(), roles, request.scope());
    }

    private TokenResponse issueClientToken(TokenRequest request) {
        if (isBlank(request.clientId()) || isBlank(request.clientSecret())) {
            throw new IllegalArgumentException("clientId and clientSecret are required for client_credentials grant");
        }
        ClientProperties client = properties.getClients().get(request.clientId().trim());
        if (client == null || !constantTimeEquals(client.getSecret(), request.clientSecret())) {
            throw new BadCredentialsException("Invalid client credentials");
        }
        String scope = isBlank(request.scope()) ? client.getScope() : request.scope();
        return tokenService.issueToken(request.clientId().trim(), client.getRoles(), scope);
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
