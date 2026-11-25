package com.agentgate.gateway.proxy;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.events.ToolCallCompletedEvent;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolCallExecutor;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.guard.GuardChain;
import com.agentgate.gateway.guard.GuardContext;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Proxy Pattern: the single governed front door for all AI agent tool invocations.
 * No caller invokes downstream MCP or REST tools directly.
 */
@Service
public class GovernedToolProxy {

    private final ToolRegistryService toolRegistryService;
    private final GuardChain guardChain;
    private final ToolCallExecutor toolCallExecutor;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;

    public GovernedToolProxy(
            ToolRegistryService toolRegistryService,
            GuardChain guardChain,
            ToolCallExecutor toolCallExecutor,
            ApplicationEventPublisher eventPublisher,
            MeterRegistry meterRegistry
    ) {
        this.toolRegistryService = toolRegistryService;
        this.guardChain = guardChain;
        this.toolCallExecutor = toolCallExecutor;
        this.eventPublisher = eventPublisher;
        this.meterRegistry = meterRegistry;
    }

    public ToolInvocationResult invoke(ToolCallCommand command) {
        long startNanos = System.nanoTime();
        Optional<RegisteredTool> toolOpt = toolRegistryService.findByName(command.getToolName());
        if (toolOpt.isEmpty() || !toolOpt.get().isEnabled()) {
            long latencyMs = elapsedMillis(startNanos);
            ToolInvocationResult notFound = ToolInvocationResult.blocked(
                    AuditOutcome.DENIED,
                    "Tool not found or disabled: " + command.getToolName(),
                    command.getTraceId(),
                    latencyMs
            );
            publishAuditEvent(command, notFound, latencyMs);
            return notFound;
        }

        RegisteredTool tool = toolOpt.get();
        GuardContext guardContext = new GuardContext(command, tool, false);
        guardChain.runPreCall(guardContext);

        ToolInvocationResult result;
        if (guardContext.isShortCircuited()) {
            result = guardContext.getShortCircuitResult();
        } else {
            ToolInvocationResult rawResult = toolCallExecutor.execute(tool, command);
            result = guardChain.runPostCall(guardContext, rawResult);
        }

        long totalLatencyMs = elapsedMillis(startNanos);
        result = result.withLatency(totalLatencyMs);

        recordMetrics(command.getToolName(), result.outcome(), totalLatencyMs);
        publishAuditEvent(command, result, totalLatencyMs);
        return result;
    }

    /**
     * Executes an already-approved command directly through post-call guards and downstream adapter,
     * bypassing HumanApprovalGuard re-holding.
     */
    public ToolInvocationResult executeApproved(RegisteredTool tool, ToolCallCommand command) {
        long startNanos = System.nanoTime();
        GuardContext guardContext = new GuardContext(command, tool, false);
        ToolInvocationResult rawResult = toolCallExecutor.execute(tool, command);
        ToolInvocationResult sanitized = guardChain.runPostCall(guardContext, rawResult);

        long totalLatencyMs = elapsedMillis(startNanos);
        ToolInvocationResult finalResult = sanitized.success()
                ? ToolInvocationResult.approvedSuccess(sanitized.data(), command.getApprovalId(), command.getTraceId(), totalLatencyMs)
                : sanitized.withLatency(totalLatencyMs);

        recordMetrics(command.getToolName(), finalResult.outcome(), totalLatencyMs);
        publishAuditEvent(command, finalResult, totalLatencyMs);
        return finalResult;
    }

    private void publishAuditEvent(ToolCallCommand command, ToolInvocationResult result, long latencyMs) {
        AuditOutcome auditOutcome = command.isDryRunWouldBlock()
                ? AuditOutcome.WOULD_BLOCK
                : result.outcome();
        eventPublisher.publishEvent(new ToolCallCompletedEvent(
                this,
                command.getTraceId(),
                Instant.now().truncatedTo(ChronoUnit.MILLIS),
                command.getAgentId(),
                command.getEndUserId(),
                command.getToolName(),
                command.getEffectiveArgs(),
                command.getPolicyRuleId(),
                command.getPolicyVersion(),
                command.getPolicyMode(),
                command.getApprovalId(),
                command.getApproverId(),
                command.getApprovalStatus(),
                auditOutcome,
                latencyMs,
                result.message()
        ));
    }

    private void recordMetrics(String toolName, AuditOutcome outcome, long latencyMs) {
        meterRegistry.counter("agentgate.tool.calls", "tool", toolName, "outcome", outcome.name()).increment();
        Timer.builder("agentgate.gateway.latency")
                .tag("tool", toolName)
                .tag("outcome", outcome.name())
                .register(meterRegistry)
                .record(latencyMs, TimeUnit.MILLISECONDS);
    }

    private long elapsedMillis(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
