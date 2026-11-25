package com.agentgate.gateway.command;

import com.agentgate.domain.audit.AuditOutcome;

import java.util.Collections;
import java.util.Map;

/**
 * Structured deterministic result returned to AI agents or approval execution callers.
 */
public record ToolInvocationResult(
        boolean success,
        AuditOutcome outcome,
        String message,
        Object data,
        String approvalId,
        String traceId,
        long latencyMs,
        Map<String, Object> metadata
) {

    public static ToolInvocationResult success(Object data, String traceId, long latencyMs) {
        return new ToolInvocationResult(true, AuditOutcome.ALLOWED, "OK", data, null, traceId, latencyMs, Collections.emptyMap());
    }

    public static ToolInvocationResult approvedSuccess(Object data, String approvalId, String traceId, long latencyMs) {
        return new ToolInvocationResult(true, AuditOutcome.APPROVED_EXECUTED, "Approved and executed", data, approvalId, traceId, latencyMs, Collections.emptyMap());
    }

    public static ToolInvocationResult blocked(AuditOutcome outcome, String message, String traceId, long latencyMs) {
        return new ToolInvocationResult(false, outcome, message, null, null, traceId, latencyMs, Collections.emptyMap());
    }

    public static ToolInvocationResult pendingApproval(String approvalId, String message, String traceId, long latencyMs) {
        return new ToolInvocationResult(false, AuditOutcome.APPROVAL_PENDING, message, null, approvalId, traceId, latencyMs,
                Map.of("status", "APPROVAL_PENDING", "approvalId", approvalId));
    }

    public ToolInvocationResult withData(Object newData) {
        return new ToolInvocationResult(success, outcome, message, newData, approvalId, traceId, latencyMs, metadata);
    }

    public ToolInvocationResult withLatency(long newLatencyMs) {
        return new ToolInvocationResult(success, outcome, message, data, approvalId, traceId, newLatencyMs, metadata);
    }
}
