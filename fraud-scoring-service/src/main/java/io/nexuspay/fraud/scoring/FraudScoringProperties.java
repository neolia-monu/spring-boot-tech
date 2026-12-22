package io.nexuspay.fraud.scoring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

@ConfigurationProperties(prefix = "nexuspay.fraud")
public class FraudScoringProperties {

    private String capMode = "AP";
    private int alertThreshold = 60;
    private BigDecimal highValueThreshold = new BigDecimal("10000");
    private int velocityWindowMinutes = 10;
    private int velocitySpikeCount = 3;
    private String flaggedPattern = "(?i)(sanctioned|urgent-wire|shell)";
    private Topics topics = new Topics();

    public String getCapMode() { return capMode; }
    public void setCapMode(String capMode) { this.capMode = capMode; }
    public int getAlertThreshold() { return alertThreshold; }
    public void setAlertThreshold(int alertThreshold) { this.alertThreshold = alertThreshold; }
    public BigDecimal getHighValueThreshold() { return highValueThreshold; }
    public void setHighValueThreshold(BigDecimal highValueThreshold) { this.highValueThreshold = highValueThreshold; }
    public int getVelocityWindowMinutes() { return velocityWindowMinutes; }
    public void setVelocityWindowMinutes(int velocityWindowMinutes) { this.velocityWindowMinutes = velocityWindowMinutes; }
    public int getVelocitySpikeCount() { return velocitySpikeCount; }
    public void setVelocitySpikeCount(int velocitySpikeCount) { this.velocitySpikeCount = velocitySpikeCount; }
    public String getFlaggedPattern() { return flaggedPattern; }
    public void setFlaggedPattern(String flaggedPattern) { this.flaggedPattern = flaggedPattern; }
    public Topics getTopics() { return topics; }
    public void setTopics(Topics topics) { this.topics = topics; }

    public static class Topics {
        private String ledgerEvents = "ledger.events.v1";
        private String fraudAlerts = "fraud.alerts.v1";

        public String getLedgerEvents() { return ledgerEvents; }
        public void setLedgerEvents(String ledgerEvents) { this.ledgerEvents = ledgerEvents; }
        public String getFraudAlerts() { return fraudAlerts; }
        public void setFraudAlerts(String fraudAlerts) { this.fraudAlerts = fraudAlerts; }
    }
}
