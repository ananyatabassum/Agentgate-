package com.agentgate.gateway.guard;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Pre-call guard #6: Holds HIGH-risk or REQUIRE_APPROVAL calls in PENDING human approval state (FR4).
 */
@Component
@Order(60)
public class HumanApprovalGuard implements PreCallGuard {

    public interface ApprovalGateHandler {
        ToolInvocationResult holdForApproval(RegisteredTool tool, ToolCallCommand command);
    }

    private final ObjectProvider<ApprovalGateHandler> approvalGateHandler;

    public HumanApprovalGuard(ObjectProvider<ApprovalGateHandler> approvalGateHandler) {
        this.approvalGateHandler = approvalGateHandler;
    }

    @Override
    public String name() {
        return "HumanApprovalGuard";
    }

    @Override
    public void check(GuardContext context) {
        if (!"PENDING".equals(context.getCommand().getApprovalStatus())) {
            context.addTrace(name(), true, "No human approval required");
            return;
        }
        ApprovalGateHandler handler = approvalGateHandler.getIfAvailable();
        if (handler == null) {
            context.addTrace(name(), false, "Approval required but handler not configured");
            return;
        }
        ToolInvocationResult pendingResult = handler.holdForApproval(context.getTool(), context.getCommand());
        context.addTrace(name(), false, "Held in PENDING state: approvalId=" + pendingResult.approvalId());
        context.shortCircuit(pendingResult);
    }
}
