package com.agentgate.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "agentgate")
public class AgentGateProperties {

    private Admin admin = new Admin();
    private Approval approval = new Approval();
    private Policy policy = new Policy();
    private Guard guard = new Guard();
    private Resilience resilience = new Resilience();

    public Admin getAdmin() {
        return admin;
    }

    public Approval getApproval() {
        return approval;
    }

    public Policy getPolicy() {
        return policy;
    }

    public Guard getGuard() {
        return guard;
    }

    public Resilience getResilience() {
        return resilience;
    }

    public static class Admin {
        private String username = "admin";
        private String password = "admin123";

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
    }

    public static class Approval {
        private long timeoutSeconds = 300;
        private long sweeperIntervalMs = 5000;
        private String webhookUrl = "";

        public long getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(long timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public long getSweeperIntervalMs() {
            return sweeperIntervalMs;
        }

        public void setSweeperIntervalMs(long sweeperIntervalMs) {
            this.sweeperIntervalMs = sweeperIntervalMs;
        }

        public String getWebhookUrl() {
            return webhookUrl;
        }

        public void setWebhookUrl(String webhookUrl) {
            this.webhookUrl = webhookUrl;
        }
    }

    public static class Policy {
        private long cacheTtlSeconds = 5;
        private long failsafeWindowSeconds = 300;

        public long getCacheTtlSeconds() {
            return cacheTtlSeconds;
        }

        public void setCacheTtlSeconds(long cacheTtlSeconds) {
            this.cacheTtlSeconds = cacheTtlSeconds;
        }

        public long getFailsafeWindowSeconds() {
            return failsafeWindowSeconds;
        }

        public void setFailsafeWindowSeconds(long failsafeWindowSeconds) {
            this.failsafeWindowSeconds = failsafeWindowSeconds;
        }
    }

    public static class Guard {
        private int maxResponseBytes = 16384;
        private int defaultRateLimitPerMinute = 60;
        private int defaultDailyQuota = 1000;
        private int defaultWriteBlastRadiusPerHour = 20;

        public int getMaxResponseBytes() {
            return maxResponseBytes;
        }

        public void setMaxResponseBytes(int maxResponseBytes) {
            this.maxResponseBytes = maxResponseBytes;
        }

        public int getDefaultRateLimitPerMinute() {
            return defaultRateLimitPerMinute;
        }

        public void setDefaultRateLimitPerMinute(int defaultRateLimitPerMinute) {
            this.defaultRateLimitPerMinute = defaultRateLimitPerMinute;
        }

        public int getDefaultDailyQuota() {
            return defaultDailyQuota;
        }

        public void setDefaultDailyQuota(int defaultDailyQuota) {
            this.defaultDailyQuota = defaultDailyQuota;
        }

        public int getDefaultWriteBlastRadiusPerHour() {
            return defaultWriteBlastRadiusPerHour;
        }

        public void setDefaultWriteBlastRadiusPerHour(int defaultWriteBlastRadiusPerHour) {
            this.defaultWriteBlastRadiusPerHour = defaultWriteBlastRadiusPerHour;
        }
    }

    public static class Resilience {
        private long timeoutSeconds = 10;
        private float failureRateThreshold = 50;
        private int slidingWindowSize = 10;
        private long waitDurationInOpenStateSeconds = 30;

        public long getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(long timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public float getFailureRateThreshold() {
            return failureRateThreshold;
        }

        public void setFailureRateThreshold(float failureRateThreshold) {
            this.failureRateThreshold = failureRateThreshold;
        }

        public int getSlidingWindowSize() {
            return slidingWindowSize;
        }

        public void setSlidingWindowSize(int slidingWindowSize) {
            this.slidingWindowSize = slidingWindowSize;
        }

        public long getWaitDurationInOpenStateSeconds() {
            return waitDurationInOpenStateSeconds;
        }

        public void setWaitDurationInOpenStateSeconds(long waitDurationInOpenStateSeconds) {
            this.waitDurationInOpenStateSeconds = waitDurationInOpenStateSeconds;
        }
    }
}
