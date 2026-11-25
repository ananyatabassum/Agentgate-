package com.agentgate.gateway.guard;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.events.LimitBreachedEvent;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.security.AgentService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pre-call guard #4: Rolling 1-hour blast-radius cap on WRITE tool calls per agent (FR6).
 */
@Component
@Order(40)
public class BlastRadiusGuard implements PreCallGuard {

    private final AgentService agentService;
    private final AgentGateProperties properties;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;
    private final ConcurrentHashMap<String, RollingWindow> windows = new ConcurrentHashMap<>();

    public BlastRadiusGuard(
            AgentService agentService,
            AgentGateProperties properties,
            ApplicationEventPublisher eventPublisher,
            MeterRegistry meterRegistry
    ) {
        this.agentService = agentService;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public String name() {
        return "BlastRadiusGuard";
    }

    @Override
    public void check(GuardContext context) {
        if (context.getTool().getOperationType() != OperationType.WRITE) {
            context.addTrace(name(), true, "READ tool exempt from WRITE blast-radius cap");
            return;
        }
        String agentId = context.getCommand().getAgentId();
        int maxWritesPerHour = agentService.findByAgentId(agentId)
                .map(AgentProfile::getWriteBlastRadiusPerHour)
                .orElse(properties.getGuard().getDefaultWriteBlastRadiusPerHour());

        RollingWindow window = windows.computeIfAbsent(agentId, k -> new RollingWindow());
        if (!window.tryRecord(maxWritesPerHour)) {
            String msg = "WRITE blast-radius cap exceeded (" + maxWritesPerHour + "/hour) for agent=" + agentId;
            context.addTrace(name(), false, msg);
            meterRegistry.counter("agentgate.limits.breached", "type", "BLAST_RADIUS", "agent", agentId).increment();
            eventPublisher.publishEvent(new LimitBreachedEvent(
                    this, agentId, context.getTool().getName(), "WRITE_BLAST_RADIUS", msg));
            context.shortCircuit(ToolInvocationResult.blocked(
                    AuditOutcome.BLAST_RADIUS_EXCEEDED,
                    msg,
                    context.getCommand().getTraceId(),
                    0L
            ));
            return;
        }
        context.addTrace(name(), true, "Within WRITE blast-radius cap (" + maxWritesPerHour + "/hour)");
    }

    public void resetWindows() {
        windows.clear();
    }

    private static final class RollingWindow {
        private final ReentrantLock lock = new ReentrantLock();
        private final Deque<Instant> timestamps = new ArrayDeque<>();

        boolean tryRecord(int maxPerHour) {
            lock.lock();
            try {
                Instant now = Instant.now();
                Instant cutoff = now.minus(1, ChronoUnit.HOURS);
                while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                    timestamps.removeFirst();
                }
                if (timestamps.size() >= maxPerHour) {
                    return false;
                }
                timestamps.addLast(now);
                return true;
            } finally {
                lock.unlock();
            }
        }
    }
}
