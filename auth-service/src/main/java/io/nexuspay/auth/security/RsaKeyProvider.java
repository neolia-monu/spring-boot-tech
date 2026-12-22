package io.nexuspay.auth.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import io.nexuspay.auth.config.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

@Component
public class RsaKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(RsaKeyProvider.class);

    private final RSAKey rsaKey;
    private final JWKSet publicJwkSet;
    private final JWKSource<SecurityContext> jwkSource;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public RsaKeyProvider(AuthProperties properties) {
        String kid = (properties.getJwtKid() == null || properties.getJwtKid().isBlank())
                ? "nexuspay-dev-key-1"
                : properties.getJwtKid().trim();

        KeyPair keyPair = loadOrGenerateKeyPair(properties);
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
        RSAPrivateKey privateKey = (RSAPrivateKey) keyPair.getPrivate();

        this.rsaKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(kid)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();

        this.publicJwkSet = new JWKSet(this.rsaKey.toPublicJWK());
        this.jwkSource = new ImmutableJWKSet<>(new JWKSet(this.rsaKey));
        this.jwtEncoder = new NimbusJwtEncoder(this.jwkSource);
        this.jwtDecoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
    }

    public RSAKey rsaKey() {
        return rsaKey;
    }

    public JWKSet publicJwkSet() {
        return publicJwkSet;
    }

    public JWKSource<SecurityContext> jwkSource() {
        return jwkSource;
    }

    public JwtEncoder jwtEncoder() {
        return jwtEncoder;
    }

    public JwtDecoder jwtDecoder() {
        return jwtDecoder;
    }

    private KeyPair loadOrGenerateKeyPair(AuthProperties properties) {
        String privatePem = properties.getRsaPrivateKeyPem();
        String publicPem = properties.getRsaPublicKeyPem();
        if (hasText(privatePem) && hasText(publicPem)) {
            log.info("Loading RS256 signing key pair from configured Vault/property PEM (kid={})", properties.getJwtKid());
            return parseKeyPair(privatePem, publicPem);
        }
        log.warn("No RS256 PEM keys configured; generating ephemeral 2048-bit RSA key pair (dev fallback, kid={})",
                properties.getJwtKid());
        return generateKeyPair();
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate ephemeral RSA key pair", ex);
        }
    }

    private static KeyPair parseKeyPair(String privatePem, String publicPem) {
        try {
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            byte[] privateBytes = decodePem(privatePem, "PRIVATE KEY");
            byte[] publicBytes = decodePem(publicPem, "PUBLIC KEY");
            RSAPrivateKey privateKey = (RSAPrivateKey) keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateBytes));
            RSAPublicKey publicKey = (RSAPublicKey) keyFactory.generatePublic(new X509EncodedKeySpec(publicBytes));
            return new KeyPair(publicKey, privateKey);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse configured RSA PEM key pair", ex);
        }
    }

    private static byte[] decodePem(String pem, String label) {
        String stripped = pem
                .replace("-----BEGIN " + label + "-----", "")
                .replace("-----END " + label + "-----", "")
                .replaceAll("\\s+", "");
        return Base64.getDecoder().decode(stripped);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
