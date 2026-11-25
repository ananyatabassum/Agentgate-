package com.agentgate.domain.killswitch;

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
 * Instant circuit-cut rule disabling an agent, a tool, or all WRITE tools.
 */
@Entity
@Table(name = "kill_switch_rules")
public class KillSwitchRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private KillSwitchScope scope;

    @Column(name = "target_value", nullable = false, length = 128)
    private String targetValue;

    @Column(nullable = false)
    private boolean active = true;

    @Column(length = 512)
    private String reason;

    @Column(name = "activated_by", nullable = false, length = 128)
    private String activatedBy;

    @Column(name = "activated_at", nullable = false, updatable = false)
    private Instant activatedAt;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    @PrePersist
    void onCreate() {
        if (this.activatedAt == null) {
            this.activatedAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public KillSwitchScope getScope() {
        return scope;
    }

    public void setScope(KillSwitchScope scope) {
        this.scope = scope;
    }

    public String getTargetValue() {
        return targetValue;
    }

    public void setTargetValue(String targetValue) {
        this.targetValue = targetValue;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getActivatedBy() {
        return activatedBy;
    }

    public void setActivatedBy(String activatedBy) {
        this.activatedBy = activatedBy;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }

    public void setActivatedAt(Instant activatedAt) {
        this.activatedAt = activatedAt;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    public void setDeactivatedAt(Instant deactivatedAt) {
        this.deactivatedAt = deactivatedAt;
    }
}
