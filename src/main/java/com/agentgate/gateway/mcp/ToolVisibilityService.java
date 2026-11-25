package com.agentgate.gateway.mcp;

import com.agentgate.domain.killswitch.KillSwitchRule;
import com.agentgate.domain.killswitch.KillSwitchRuleRepository;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.resilience.ToolResilienceDecorator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Dynamically filters tools exposed in MCP tools/list by enabled flag,
 * Resilience4j circuit-breaker health (FR10), kill switches (FR8), and agent policy permissions (FR1).
 */
@Service
public class ToolVisibilityService {

    public interface AgentToolVisibilityFilter {
        boolean isToolPotentiallyPermitted(String agentId, RegisteredTool tool);
    }

    private final RegisteredToolRepository toolRepository;
    private final ToolResilienceDecorator resilienceDecorator;
    private final KillSwitchRuleRepository killSwitchRepository;
    private final ObjectProvider<AgentToolVisibilityFilter> policyVisibilityFilter;

    public ToolVisibilityService(
            RegisteredToolRepository toolRepository,
            ToolResilienceDecorator resilienceDecorator,
            KillSwitchRuleRepository killSwitchRepository,
            ObjectProvider<AgentToolVisibilityFilter> policyVisibilityFilter
    ) {
        this.toolRepository = toolRepository;
        this.resilienceDecorator = resilienceDecorator;
        this.killSwitchRepository = killSwitchRepository;
        this.policyVisibilityFilter = policyVisibilityFilter;
    }

    public List<RegisteredTool> getHealthyToolsForAgent(String agentId) {
        List<KillSwitchRule> activeKills = killSwitchRepository.findAllByActiveTrueOrderByActivatedAtDesc();
        if (isAgentKilled(activeKills, agentId)) {
            return List.of();
        }
        boolean allWriteKilled = isAllWriteKilled(activeKills);
        AgentToolVisibilityFilter filter = policyVisibilityFilter.getIfAvailable();

        return toolRepository.findAllByEnabledTrueOrderByNameAsc().stream()
                .filter(tool -> !allWriteKilled || tool.getOperationType() != OperationType.WRITE)
                .filter(tool -> !isToolKilled(activeKills, tool.getName()))
                .filter(tool -> resilienceDecorator.isToolHealthy(tool.getName()))
                .filter(tool -> filter == null || filter.isToolPotentiallyPermitted(agentId, tool))
                .toList();
    }

    public List<RegisteredTool> getAllHealthyTools() {
        return toolRepository.findAllByEnabledTrueOrderByNameAsc().stream()
                .filter(tool -> resilienceDecorator.isToolHealthy(tool.getName()))
                .toList();
    }

    private boolean isAgentKilled(List<KillSwitchRule> rules, String agentId) {
        return agentId != null && rules.stream()
                .anyMatch(r -> r.getScope() == KillSwitchScope.AGENT && agentId.equals(r.getTargetValue()));
    }

    private boolean isToolKilled(List<KillSwitchRule> rules, String toolName) {
        return rules.stream()
                .anyMatch(r -> r.getScope() == KillSwitchScope.TOOL && toolName.equals(r.getTargetValue()));
    }

    private boolean isAllWriteKilled(List<KillSwitchRule> rules) {
        return rules.stream().anyMatch(r -> r.getScope() == KillSwitchScope.ALL_WRITE);
    }
}
