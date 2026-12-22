package io.nexuspay.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "nexuspay.security")
public class AuthProperties {

    private String issuerUri = "http://localhost:8081";
    private Duration accessTokenTtl = Duration.ofMinutes(15);
    private String jwtKid = "nexuspay-dev-key-1";
    private String rsaPrivateKeyPem;
    private String rsaPublicKeyPem;
    private Map<String, ClientProperties> clients = new LinkedHashMap<>();

    public String getIssuerUri() {
        return issuerUri;
    }

    public void setIssuerUri(String issuerUri) {
        this.issuerUri = issuerUri;
    }

    public Duration getAccessTokenTtl() {
        return accessTokenTtl;
    }

    public void setAccessTokenTtl(Duration accessTokenTtl) {
        this.accessTokenTtl = accessTokenTtl;
    }

    public String getJwtKid() {
        return jwtKid;
    }

    public void setJwtKid(String jwtKid) {
        this.jwtKid = jwtKid;
    }

    public String getRsaPrivateKeyPem() {
        return rsaPrivateKeyPem;
    }

    public void setRsaPrivateKeyPem(String rsaPrivateKeyPem) {
        this.rsaPrivateKeyPem = rsaPrivateKeyPem;
    }

    public String getRsaPublicKeyPem() {
        return rsaPublicKeyPem;
    }

    public void setRsaPublicKeyPem(String rsaPublicKeyPem) {
        this.rsaPublicKeyPem = rsaPublicKeyPem;
    }

    public Map<String, ClientProperties> getClients() {
        return clients;
    }

    public void setClients(Map<String, ClientProperties> clients) {
        this.clients = clients;
    }

    public static class ClientProperties {
        private String secret;
        private List<String> roles = List.of("ROLE_SERVICE");
        private String scope = "ledger:read ledger:write";

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public List<String> getRoles() {
            return roles;
        }

        public void setRoles(List<String> roles) {
            this.roles = roles;
        }

        public String getScope() {
            return scope;
        }

        public void setScope(String scope) {
            this.scope = scope;
        }
    }
}
