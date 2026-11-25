package com.agentgate.domain.audit;

import com.agentgate.domain.policy.PolicyMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Tamper-evident hash-chained audit record for every governed tool call.
 */
@Entity
@Table(
        name = "audit_records",
        indexes = {
                @Index(name = "idx_audit_agent_ts", columnList = "agent_id, timestamp"),
                @Index(name = "idx_audit_user_ts", columnList = "end_user_id, timestamp"),
                @Index(name = "idx_audit_tool_ts", columnList = "tool_name, timestamp"),
                @Index(name = "idx_audit_outcome_ts", columnList = "outcome, timestamp")
        }
)
public class AuditRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sequence_number", nullable = false, unique = true)
    private Long sequenceNumber;

    @Column(name = "prev_hash", nullable = false, length = 64)
    private String prevHash;

    @Column(name = "record_hash", nullable = false, length = 64)
    private String recordHash;

    @Column(name = "trace_id", nullable = false, length = 64)
    private String traceId;

    @Column(nullable = false)
    private Instant timestamp;

    @Column(name = "agent_id", nullable = false, length = 128)
    private String agentId;

    @Column(name = "end_user_id", length = 128)
    private String endUserId;

    @Column(name = "tool_name", nullable = false, length = 128)
    private String toolName;

    @Column(name = "redacted_args_json", columnDefinition = "TEXT", nullable = false)
    private String redactedArgsJson;

    @Column(name = "deciding_rule_id", length = 128)
    private String decidingRuleId;

    @Column(name = "policy_version", nullable = false)
    private int policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "policy_mode", nullable = false, length = 16)
    private PolicyMode policyMode;

    @Column(name = "approval_id", length = 64)
    private String approvalId;

    @Column(name = "approver_id", length = 128)
    private String approverId;

    @Column(name = "approval_status", length = 32)
    private String approvalStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AuditOutcome outcome;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(columnDefinition = "TEXT")
    private String explanation;

    public Long getId() {
        return id;
    }

    public Long getSequenceNumber() {
        return sequenceNumber;
    }

    public void setSequenceNumber(Long sequenceNumber) {
        this.sequenceNumber = sequenceNumber;
    }

    public String getPrevHash() {
        return prevHash;
    }

    public void setPrevHash(String prevHash) {
        this.prevHash = prevHash;
    }

    public String getRecordHash() {
        return recordHash;
    }

    public void setRecordHash(String recordHash) {
        this.recordHash = recordHash;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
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

    public String getRedactedArgsJson() {
        return redactedArgsJson;
    }

    public void setRedactedArgsJson(String redactedArgsJson) {
        this.redactedArgsJson = redactedArgsJson;
    }

    public String getDecidingRuleId() {
        return decidingRuleId;
    }

    public void setDecidingRuleId(String decidingRuleId) {
        this.decidingRuleId = decidingRuleId;
    }

    public int getPolicyVersion() {
        return policyVersion;
    }

    public void setPolicyVersion(int policyVersion) {
        this.policyVersion = policyVersion;
    }

    public PolicyMode getPolicyMode() {
        return policyMode;
    }

    public void setPolicyMode(PolicyMode policyMode) {
        this.policyMode = policyMode;
    }

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }

    public String getApproverId() {
        return approverId;
    }

    public void setApproverId(String approverId) {
        this.approverId = approverId;
    }

    public String getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(String approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public AuditOutcome getOutcome() {
        return outcome;
    }

    public void setOutcome(AuditOutcome outcome) {
        this.outcome = outcome;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }
}
