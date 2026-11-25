package com.agentgate.gateway.command;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.gateway.adapter.DownstreamToolAdapter;
import com.agentgate.resilience.ToolResilienceDecorator;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Command Executor dispatching a ToolCallCommand to the matching DownstreamToolAdapter
 * wrapped in Resilience4j CircuitBreaker and TimeLimiter decorators.
 */
@Service
public class ToolCallExecutor {

    private final List<DownstreamToolAdapter> adapters;
    private final ToolResilienceDecorator resilienceDecorator;

    public ToolCallExecutor(List<DownstreamToolAdapter> adapters, ToolResilienceDecorator resilienceDecorator) {
        this.adapters = adapters;
        this.resilienceDecorator = resilienceDecorator;
    }

    public ToolInvocationResult execute(RegisteredTool tool, ToolCallCommand command) {
        DownstreamToolAdapter adapter = adapters.stream()
                .filter(a -> a.supports(tool.getToolType()))
                .findFirst()
                .orElse(null);
        if (adapter == null) {
            return ToolInvocationResult.blocked(
                    AuditOutcome.DOWNSTREAM_ERROR,
                    "No downstream adapter registered for toolType=" + tool.getToolType(),
                    command.getTraceId(),
                    0L
            );
        }
        return resilienceDecorator.executeWithResilience(adapter, tool, command);
    }
}
