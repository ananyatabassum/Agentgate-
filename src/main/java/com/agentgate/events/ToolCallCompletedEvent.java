package com.agentgate.events;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.policy.PolicyMode;
import org.springframework.context.ApplicationEvent;

import java.time.Instant;
import java.util.Map;

public class ToolCallCompletedEvent extends ApplicationEvent {

    private final String traceId;
    private final Instant timestamp;
    private final String agentId;
    private final String endUserId;
    private final String toolName;
    private final Map<String, Object> arguments;
    private final String decidingRuleId;
    private final int policyVersion;
    private final PolicyMode policyMode;
    private final String approvalId;
    private final String approverId;
    private final String approvalStatus;
    private final AuditOutcome outcome;
    private final long latencyMs;
    private final String explanation;

    public ToolCallCompletedEvent(
            Object source,
            String traceId,
            Instant timestamp,
            String agentId,
            String endUserId,
            String toolName,
            Map<String, Object> arguments,
            String decidingRuleId,
            int policyVersion,
            PolicyMode policyMode,
            String approvalId,
            String approverId,
            String approvalStatus,
            AuditOutcome outcome,
            long latencyMs,
            String explanation
    ) {
        super(source);
        this.traceId = traceId;
        this.timestamp = timestamp;
        this.agentId = agentId;
        this.endUserId = endUserId;
        this.toolName = toolName;
        this.arguments = arguments;
        this.decidingRuleId = decidingRuleId;
        this.policyVersion = policyVersion;
        this.policyMode = policyMode != null ? policyMode : PolicyMode.ENFORCED;
        this.approvalId = approvalId;
        this.approverId = approverId;
        this.approvalStatus = approvalStatus;
        this.outcome = outcome;
        this.latencyMs = latencyMs;
        this.explanation = explanation;
    }

    public String getTraceId() {
        return traceId;
    }

    public Instant getEventTimestamp() {
        return timestamp;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getEndUserId() {
        return endUserId;
    }

    public String getToolName() {
        return toolName;
    }

    public Map<String, Object> getArguments() {
        return arguments;
    }

    public String getDecidingRuleId() {
        return decidingRuleId;
    }

    public int getPolicyVersion() {
        return policyVersion;
    }

    public PolicyMode getPolicyMode() {
        return policyMode;
    }

    public String getApprovalId() {
        return approvalId;
    }

    public String getApproverId() {
        return approverId;
    }

    public String getApprovalStatus() {
        return approvalStatus;
    }

    public AuditOutcome getOutcome() {
        return outcome;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public String getExplanation() {
        return explanation;
    }
}
