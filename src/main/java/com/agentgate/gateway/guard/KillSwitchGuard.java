package com.agentgate.gateway.guard;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.killswitch.KillSwitchRule;
import com.agentgate.domain.killswitch.KillSwitchService;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.gateway.command.ToolInvocationResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pre-call guard #1: Instant kill switch blocking disabled agents, tools, or all WRITE tools (FR8).
 */
@Component
@Order(10)
public class KillSwitchGuard implements PreCallGuard {

    private final KillSwitchService killSwitchService;

    public KillSwitchGuard(KillSwitchService killSwitchService) {
        this.killSwitchService = killSwitchService;
    }

    @Override
    public String name() {
        return "KillSwitchGuard";
    }

    @Override
    public void check(GuardContext context) {
        List<KillSwitchRule> activeRules = killSwitchService.findActive();
        String agentId = context.getCommand().getAgentId();
        String toolName = context.getTool().getName();
        boolean isWrite = context.getTool().getOperationType() == OperationType.WRITE;

        for (KillSwitchRule rule : activeRules) {
            boolean matches = switch (rule.getScope()) {
                case AGENT -> agentId != null && agentId.equals(rule.getTargetValue());
                case TOOL -> toolName != null && toolName.equals(rule.getTargetValue());
                case ALL_WRITE -> isWrite;
            };
            if (matches) {
                String msg = "Blocked by active kill switch (" + rule.getScope() + ": " + rule.getTargetValue()
                        + ") — " + rule.getReason();
                context.addTrace(name(), false, msg);
                context.shortCircuit(ToolInvocationResult.blocked(
                        AuditOutcome.KILL_SWITCHED,
                        msg,
                        context.getCommand().getTraceId(),
                        0L
                ));
                return;
            }
        }
        context.addTrace(name(), true, "No active kill switch matched");
    }
}
