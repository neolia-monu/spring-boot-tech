package io.nexuspay.auth.security;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import io.nexuspay.auth.config.AuthProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RsaKeyProviderTest {

    @Test
    void generatesEphemeralRsaKeyPairWithConfiguredKidWhenPemAbsent() {
        AuthProperties props = new AuthProperties();
        props.setJwtKid("nexuspay-ephemeral-1");
        props.setIssuerUri("http://localhost:8081");
        props.setAccessTokenTtl(Duration.ofMinutes(15));

        RsaKeyProvider provider = new RsaKeyProvider(props);
        JWKSet jwkSet = provider.publicJwkSet();

        assertThat(jwkSet.getKeys()).hasSize(1);
        JWK jwk = jwkSet.getKeys().getFirst();
        assertThat(jwk.getKeyID()).isEqualTo("nexuspay-ephemeral-1");
        assertThat(jwk).isInstanceOf(RSAKey.class);
        assertThat(jwk.isPrivate()).isFalse();

        JwtEncoder encoder = provider.jwtEncoder();
        JwtDecoder decoder = provider.jwtDecoder();

        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("http://localhost:8081")
                .subject("alice")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("roles", List.of("ROLE_ADMIN", "ROLE_TRADER"))
                .build();

        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).keyId("nexuspay-ephemeral-1").build(),
                claims
        )).getTokenValue();

        Jwt decoded = decoder.decode(token);
        assertThat(decoded.getSubject()).isEqualTo("alice");
        assertThat(decoded.getClaimAsStringList("roles")).containsExactly("ROLE_ADMIN", "ROLE_TRADER");
    }

    @Test
    void loadsConfiguredPemKeyPairFromProperties() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        String privatePem = toPem("PRIVATE KEY", keyPair.getPrivate().getEncoded());
        String publicPem = toPem("PUBLIC KEY", keyPair.getPublic().getEncoded());

        AuthProperties props = new AuthProperties();
        props.setJwtKid("vault-key-42");
        props.setRsaPrivateKeyPem(privatePem);
        props.setRsaPublicKeyPem(publicPem);

        RsaKeyProvider provider = new RsaKeyProvider(props);
        JWKSet jwkSet = provider.publicJwkSet();

        assertThat(jwkSet.getKeys()).hasSize(1);
        assertThat(jwkSet.getKeys().getFirst().getKeyID()).isEqualTo("vault-key-42");
        assertThat(provider.rsaKey().toRSAPublicKey()).isEqualTo(keyPair.getPublic());
    }

    private static String toPem(String type, byte[] encoded) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(encoded);
        return "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----";
    }
}
