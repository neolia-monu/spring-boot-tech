package io.nexuspay.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "nexuspay.gateway")
public class GatewayProperties {

    private Routes routes = new Routes();
    private RateLimit rateLimit = new RateLimit();

    public Routes getRoutes() {
        return routes;
    }

    public void setRoutes(Routes routes) {
        this.routes = routes;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public static class Routes {
        private String authUri = "lb://auth-service";
        private String ledgerUri = "lb://ledger-service";
        private String accountsUri = "lb://account-query-service";
        private String settlementsUri = "lb://settlement-batch-service";

        public String getAuthUri() {
            return authUri;
        }

        public void setAuthUri(String authUri) {
            this.authUri = authUri;
        }

        public String getLedgerUri() {
            return ledgerUri;
        }

        public void setLedgerUri(String ledgerUri) {
            this.ledgerUri = ledgerUri;
        }

        public String getAccountsUri() {
            return accountsUri;
        }

        public void setAccountsUri(String accountsUri) {
            this.accountsUri = accountsUri;
        }

        public String getSettlementsUri() {
            return settlementsUri;
        }

        public void setSettlementsUri(String settlementsUri) {
            this.settlementsUri = settlementsUri;
        }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int replenishRate = 20;
        private int burstCapacity = 40;
        private int requestedTokens = 1;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getReplenishRate() {
            return replenishRate;
        }

        public void setReplenishRate(int replenishRate) {
            this.replenishRate = replenishRate;
        }

        public int getBurstCapacity() {
            return burstCapacity;
        }

        public void setBurstCapacity(int burstCapacity) {
            this.burstCapacity = burstCapacity;
        }

        public int getRequestedTokens() {
            return requestedTokens;
        }

        public void setRequestedTokens(int requestedTokens) {
            this.requestedTokens = requestedTokens;
        }
    }
}
