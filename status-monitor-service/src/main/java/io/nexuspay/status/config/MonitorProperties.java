package io.nexuspay.status.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "nexuspay.monitor")
public class MonitorProperties {

    private boolean pollingEnabled = true;
    private Duration pollInterval = Duration.ofSeconds(15);
    private Duration initialDelay = Duration.ofSeconds(1);
    private Duration requestTimeout = Duration.ofSeconds(2);
    private int historySize = 60;
    private int maxIncidents = 200;
    private SecuritySettings security = new SecuritySettings();
    private List<TargetConfig> targets = new ArrayList<>();

    public boolean isPollingEnabled() {
        return pollingEnabled;
    }

    public void setPollingEnabled(boolean pollingEnabled) {
        this.pollingEnabled = pollingEnabled;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    public Duration getInitialDelay() {
        return initialDelay;
    }

    public void setInitialDelay(Duration initialDelay) {
        this.initialDelay = initialDelay;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public int getHistorySize() {
        return historySize;
    }

    public void setHistorySize(int historySize) {
        this.historySize = historySize;
    }

    public int getMaxIncidents() {
        return maxIncidents;
    }

    public void setMaxIncidents(int maxIncidents) {
        this.maxIncidents = maxIncidents;
    }

    public SecuritySettings getSecurity() {
        return security;
    }

    public void setSecurity(SecuritySettings security) {
        this.security = security;
    }

    public List<TargetConfig> getTargets() {
        return targets;
    }

    public void setTargets(List<TargetConfig> targets) {
        this.targets = targets != null ? new ArrayList<>(targets) : new ArrayList<>();
    }

    public static class SecuritySettings {
        private String username = "ops";
        private String password = "nexuspay-ops-dev";
        private String apiKey = "nexuspay-internal-monitor-dev-key";

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }
    }

    public static class TargetConfig {
        private String id;
        private String name;
        private String tier;
        private String url;
        private String description = "";

        public TargetConfig() {
        }

        public TargetConfig(String id, String name, String tier, String url, String description) {
            this.id = id;
            this.name = name;
            this.tier = tier;
            this.url = url;
            this.description = description != null ? description : "";
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getTier() {
            return tier;
        }

        public void setTier(String tier) {
            this.tier = tier;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description != null ? description : "";
        }

        public String healthEndpoint() {
            String base = url != null ? url.trim() : "";
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base.endsWith("/actuator/health") ? base : base + "/actuator/health";
        }
    }
}
