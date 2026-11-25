package com.agentgate.gateway.guard;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.policy.PolicyDecision;
import com.agentgate.gateway.policy.PolicyEngine;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Pre-call guard #5: Evaluates default-deny policies (ALLOW / DENY / REQUIRE_APPROVAL / DRY_RUN).
 */
@Component
@Order(50)
public class PolicyEvaluationGuard implements PreCallGuard {

    public static final String ATTR_APPROVAL_REQUIRED = "approvalRequired";

    private final PolicyEngine policyEngine;

    public PolicyEvaluationGuard(PolicyEngine policyEngine) {
        this.policyEngine = policyEngine;
    }

    @Override
    public String name() {
        return "PolicyEvaluationGuard";
    }

    @Override
    public void check(GuardContext context) {
        PolicyDecision decision = policyEngine.evaluate(context.getCommand(), context.getTool().getRiskLevel());
        context.getCommand().setPolicyRuleId(decision.matchedRuleId());
        context.getCommand().setPolicyVersion(decision.policyVersion());
        context.getCommand().setPolicyMode(decision.policyMode());
        context.getCommand().setDryRunWouldBlock(decision.dryRunWouldBlock());

        if (decision.dryRunWouldBlock()) {
            context.addTrace(name(), true, "WOULD_BLOCK (DRY_RUN): " + decision.explanation());
            return;
        }

        if (decision.effect() == PolicyEffect.DENY) {
            context.addTrace(name(), false, decision.explanation());
            context.shortCircuit(ToolInvocationResult.blocked(
                    AuditOutcome.DENIED,
                    decision.explanation(),
                    context.getCommand().getTraceId(),
                    0L
            ));
            return;
        }

        if (decision.effect() == PolicyEffect.REQUIRE_APPROVAL
                || context.getTool().getRiskLevel() == RiskLevel.HIGH) {
            context.addTrace(name(), true, "Human approval required: " + decision.explanation());
            // Marked for HumanApprovalGuard (@Order(60)) via command/context attribute
            context.getCommand().setApprovalStatus("PENDING");
            return;
        }

        context.addTrace(name(), true, decision.explanation());
    }
}
