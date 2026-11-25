package com.agentgate.domain.agent;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Registered AI agent identity profile governing clearance level, quotas, and blast-radius limits.
 */
@Entity
@Table(name = "agent_profiles")
public class AgentProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "agent_id", nullable = false, unique = true, length = 128)
    private String agentId;

    @Column(name = "display_name", nullable = false, length = 256)
    private String displayName;

    @Column(name = "client_secret_encoded", nullable = false, length = 256)
    private String clientSecretEncoded;

    @Enumerated(EnumType.STRING)
    @Column(name = "clearance_level", nullable = false, length = 32)
    private ClearanceLevel clearanceLevel = ClearanceLevel.STANDARD;

    @Column(name = "rate_limit_per_minute", nullable = false)
    private int rateLimitPerMinute = 60;

    @Column(name = "daily_quota", nullable = false)
    private int dailyQuota = 1000;

    @Column(name = "write_blast_radius_per_hour", nullable = false)
    private int writeBlastRadiusPerHour = 20;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String agentId) {
        this.agentId = agentId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getClientSecretEncoded() {
        return clientSecretEncoded;
    }

    public void setClientSecretEncoded(String clientSecretEncoded) {
        this.clientSecretEncoded = clientSecretEncoded;
    }

    public ClearanceLevel getClearanceLevel() {
        return clearanceLevel;
    }

    public void setClearanceLevel(ClearanceLevel clearanceLevel) {
        this.clearanceLevel = clearanceLevel;
    }

    public int getRateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public void setRateLimitPerMinute(int rateLimitPerMinute) {
        this.rateLimitPerMinute = rateLimitPerMinute;
    }

    public int getDailyQuota() {
        return dailyQuota;
    }

    public void setDailyQuota(int dailyQuota) {
        this.dailyQuota = dailyQuota;
    }

    public int getWriteBlastRadiusPerHour() {
        return writeBlastRadiusPerHour;
    }

    public void setWriteBlastRadiusPerHour(int writeBlastRadiusPerHour) {
        this.writeBlastRadiusPerHour = writeBlastRadiusPerHour;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
