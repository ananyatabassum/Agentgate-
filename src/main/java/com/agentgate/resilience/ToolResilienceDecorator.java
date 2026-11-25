package com.agentgate.resilience;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.events.ToolHealthChangedEvent;
import com.agentgate.gateway.adapter.DownstreamToolAdapter;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Decorator wrapping DownstreamToolAdapter execution with per-tool Resilience4j CircuitBreaker and TimeLimiter.
 */
@Component
public class ToolResilienceDecorator {

    private static final Logger log = LoggerFactory.getLogger(ToolResilienceDecorator.class);

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final TimeLimiterRegistry timeLimiterRegistry;
    private final ApplicationEventPublisher eventPublisher;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final Set<String> registeredListeners = ConcurrentHashMap.newKeySet();

    public ToolResilienceDecorator(
            CircuitBreakerRegistry circuitBreakerRegistry,
            TimeLimiterRegistry timeLimiterRegistry,
            ApplicationEventPublisher eventPublisher
    ) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.timeLimiterRegistry = timeLimiterRegistry;
        this.eventPublisher = eventPublisher;
    }

    public CircuitBreaker getCircuitBreaker(String toolName) {
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker(toolName);
        if (registeredListeners.add(toolName)) {
            cb.getEventPublisher().onStateTransition(event -> {
                log.info("CircuitBreaker state transition tool={} transition={}",
                        toolName, event.getStateTransition());
                eventPublisher.publishEvent(new ToolHealthChangedEvent(
                        this, toolName, event.getStateTransition().getToState()));
            });
        }
        return cb;
    }

    public boolean isToolHealthy(String toolName) {
        CircuitBreaker.State state = getCircuitBreaker(toolName).getState();
        return state != CircuitBreaker.State.OPEN && state != CircuitBreaker.State.FORCED_OPEN;
    }

    public ToolInvocationResult executeWithResilience(
            DownstreamToolAdapter adapter,
            RegisteredTool tool,
            ToolCallCommand command
    ) {
        long start = System.currentTimeMillis();
        CircuitBreaker cb = getCircuitBreaker(tool.getName());
        TimeLimiter timeLimiter = timeLimiterRegistry.timeLimiter(tool.getName());

        Supplier<ToolInvocationResult> decorated = CircuitBreaker.decorateSupplier(cb, () -> {
            try {
                return timeLimiter.executeFutureSupplier(
                        () -> CompletableFuture.supplyAsync(() -> adapter.invoke(tool, command), virtualExecutor));
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        try {
            return decorated.get();
        } catch (CallNotPermittedException ex) {
            long latency = System.currentTimeMillis() - start;
            return ToolInvocationResult.blocked(
                    AuditOutcome.DOWNSTREAM_ERROR,
                    "Tool '" + tool.getName() + "' is temporarily unavailable (circuit breaker OPEN)",
                    command.getTraceId(),
                    latency
            );
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            log.warn("Downstream failure traceId={} tool={} err={}", command.getTraceId(), tool.getName(), ex.getMessage());
            return ToolInvocationResult.blocked(
                    AuditOutcome.DOWNSTREAM_ERROR,
                    "Downstream error for tool '" + tool.getName() + "': " + ex.getMessage(),
                    command.getTraceId(),
                    latency
            );
        }
    }
}
