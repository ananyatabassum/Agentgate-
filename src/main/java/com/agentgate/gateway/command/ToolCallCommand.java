package com.agentgate.gateway.command;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.policy.PolicyMode;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Command pattern encapsulating an agent tool invocation context so it can be validated,
 * held for approval, edited by a human approver, and executed deterministically.
 */
public class ToolCallCommand {

    private final String callId;
    private final String traceId;
    private final String agentId;
    private final String endUserId;
    private final ClearanceLevel clearanceLevel;
    private final String toolName;
    private final Map<String, Object> originalArgs;
    private Map<String, Object> effectiveArgs;
    private String policyRuleId;
    private int policyVersion;
    private PolicyMode policyMode = PolicyMode.ENFORCED;
    private boolean dryRunWouldBlock;
    private String approvalId;
    private String approverId;
    private String approvalStatus;
    private final Instant timestamp;

    public ToolCallCommand(
            String callId,
            String traceId,
            String agentId,
            String endUserId,
            ClearanceLevel clearanceLevel,
            String toolName,
            Map<String, Object> originalArgs,
            Instant timestamp
    ) {
        this.callId = callId != null ? callId : UUID.randomUUID().toString();
        this.traceId = traceId != null ? traceId : UUID.randomUUID().toString();
        this.agentId = agentId;
        this.endUserId = endUserId;
        this.clearanceLevel = clearanceLevel != null ? clearanceLevel : ClearanceLevel.STANDARD;
        this.toolName = toolName;
        this.originalArgs = originalArgs != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(originalArgs))
                : Collections.emptyMap();
        this.effectiveArgs = new LinkedHashMap<>(this.originalArgs);
        this.timestamp = timestamp != null ? timestamp : Instant.now();
    }

    public String getCallId() {
        return callId;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getEndUserId() {
        return endUserId;
    }

    public ClearanceLevel getClearanceLevel() {
        return clearanceLevel;
    }

    public String getToolName() {
        return toolName;
    }

    public Map<String, Object> getOriginalArgs() {
        return originalArgs;
    }

    public Map<String, Object> getEffectiveArgs() {
        return effectiveArgs;
    }

    public void setEffectiveArgs(Map<String, Object> effectiveArgs) {
        this.effectiveArgs = effectiveArgs != null ? new LinkedHashMap<>(effectiveArgs) : new LinkedHashMap<>();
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

    public PolicyMode getPolicyMode() {
        return policyMode;
    }

    public void setPolicyMode(PolicyMode policyMode) {
        this.policyMode = policyMode;
    }

    public boolean isDryRunWouldBlock() {
        return dryRunWouldBlock;
    }

    public void setDryRunWouldBlock(boolean dryRunWouldBlock) {
        this.dryRunWouldBlock = dryRunWouldBlock;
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

    public Instant getTimestamp() {
        return timestamp;
    }
}
