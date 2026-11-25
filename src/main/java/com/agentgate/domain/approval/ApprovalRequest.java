package com.agentgate.domain.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * Persisted human-in-the-loop approval request using the ApprovalState pattern for transitions.
 */
@Entity
@Table(name = "approval_requests")
public class ApprovalRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "approval_id", nullable = false, unique = true, length = 64)
    private String approvalId;

    @Column(name = "call_id", nullable = false, length = 64)
    private String callId;

    @Column(name = "trace_id", nullable = false, length = 64)
    private String traceId;

    @Column(name = "agent_id", nullable = false, length = 128)
    private String agentId;

    @Column(name = "end_user_id", length = 128)
    private String endUserId;

    @Column(name = "tool_name", nullable = false, length = 128)
    private String toolName;

    @Column(name = "original_args_json", columnDefinition = "TEXT", nullable = false)
    private String originalArgsJson;

    @Column(name = "effective_args_json", columnDefinition = "TEXT", nullable = false)
    private String effectiveArgsJson;

    @Column(name = "policy_rule_id", length = 128)
    private String policyRuleId;

    @Column(name = "policy_version", nullable = false)
    private int policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ApprovalStatus status = ApprovalStatus.PENDING;

    @Column(name = "approver_id", length = 128)
    private String approverId;

    @Column(name = "approver_comment", columnDefinition = "TEXT")
    private String approverComment;

    @Column(name = "execution_result_json", columnDefinition = "TEXT")
    private String executionResultJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    private Long version;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public ApprovalState currentState() {
        return ApprovalStateFactory.fromStatus(this.status);
    }

    public void approve(String approverId, String comment) {
        currentState().approve(this, approverId, comment);
    }

    public void editAndApprove(String approverId, String editedArgsJson, String comment) {
        currentState().editAndApprove(this, approverId, editedArgsJson, comment);
    }

    public void reject(String approverId, String comment) {
        currentState().reject(this, approverId, comment);
    }

    public void timeout() {
        currentState().timeout(this);
    }

    public void cancelByKillSwitch(String reason) {
        currentState().cancelByKillSwitch(this, reason);
    }

    public Long getId() {
        return id;
    }

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }

    public String getCallId() {
        return callId;
    }

    public void setCallId(String callId) {
        this.callId = callId;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String agentId) {
        this.agentId = agentId;
    }

    public String getEndUserId() {
        return endUserId;
    }

    public void setEndUserId(String endUserId) {
        this.endUserId = endUserId;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getOriginalArgsJson() {
        return originalArgsJson;
    }

    public void setOriginalArgsJson(String originalArgsJson) {
        this.originalArgsJson = originalArgsJson;
    }

    public String getEffectiveArgsJson() {
        return effectiveArgsJson;
    }

    public void setEffectiveArgsJson(String effectiveArgsJson) {
        this.effectiveArgsJson = effectiveArgsJson;
    }

    public String getPolicyRuleId() {
        return policyRuleId;
    }

    public void setPolicyRuleId(String policyRuleId) {
        this.policyRuleId = policyRuleId;
    }

    public int getPolicyVersion() {
        return policyVersion;
    }

    public void setPolicyVersion(int policyVersion) {
        this.policyVersion = policyVersion;
    }

    public ApprovalStatus getStatus() {
        return status;
    }

    public void setStatus(ApprovalStatus status) {
        this.status = status;
    }

    public String getApproverId() {
        return approverId;
    }

    public void setApproverId(String approverId) {
        this.approverId = approverId;
    }

    public String getApproverComment() {
        return approverComment;
    }

    public void setApproverComment(String approverComment) {
        this.approverComment = approverComment;
    }

    public String getExecutionResultJson() {
        return executionResultJson;
    }

    public void setExecutionResultJson(String executionResultJson) {
        this.executionResultJson = executionResultJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(Instant resolvedAt) {
        this.resolvedAt = resolvedAt;
    }
}
