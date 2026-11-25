package com.agentgate.gateway.guard;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.events.LimitBreachedEvent;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.security.AgentService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pre-call guard #3: Token-bucket per-minute rate limit and daily quota per (agent) and (agent, tool) (FR6).
 */
@Component
@Order(30)
public class RateLimitAndQuotaGuard implements PreCallGuard {

    private final AgentService agentService;
    private final AgentGateProperties properties;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;

    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, DailyCounter> dailyCounters = new ConcurrentHashMap<>();

    public RateLimitAndQuotaGuard(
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
        return "RateLimitAndQuotaGuard";
    }

    @Override
    public void check(GuardContext context) {
        String agentId = context.getCommand().getAgentId();
        String toolName = context.getTool().getName();

        AgentProfile profile = agentService.findByAgentId(agentId).orElse(null);
        int perMinuteLimit = profile != null
                ? profile.getRateLimitPerMinute()
                : properties.getGuard().getDefaultRateLimitPerMinute();
        int dailyQuota = profile != null
                ? profile.getDailyQuota()
                : properties.getGuard().getDefaultDailyQuota();

        if (!tryConsumeBucket("agent:" + agentId, perMinuteLimit)
                || !tryConsumeBucket("agent_tool:" + agentId + ":" + toolName, perMinuteLimit)) {
            breach(context, "RATE_LIMIT_PER_MINUTE",
                    "Per-minute rate limit exceeded (" + perMinuteLimit + "/min) for agent=" + agentId);
            return;
        }

        if (!tryConsumeDaily("daily:agent:" + agentId, dailyQuota)
                || !tryConsumeDaily("daily:agent_tool:" + agentId + ":" + toolName, dailyQuota)) {
            breach(context, "DAILY_QUOTA",
                    "Daily quota exceeded (" + dailyQuota + "/day) for agent=" + agentId);
            return;
        }

        context.addTrace(name(), true, "Within rate limit (" + perMinuteLimit + "/min) and daily quota (" + dailyQuota + "/day)");
    }

    public void resetCounters() {
        buckets.clear();
        dailyCounters.clear();
    }

    private void breach(GuardContext context, String limitType, String msg) {
        context.addTrace(name(), false, msg);
        meterRegistry.counter("agentgate.limits.breached", "type", limitType, "agent", context.getCommand().getAgentId()).increment();
        eventPublisher.publishEvent(new LimitBreachedEvent(
                this, context.getCommand().getAgentId(), context.getTool().getName(), limitType, msg));
        context.shortCircuit(ToolInvocationResult.blocked(
                AuditOutcome.RATE_LIMITED,
                msg,
                context.getCommand().getTraceId(),
                0L
        ));
    }

    private boolean tryConsumeBucket(String key, int capacityPerMinute) {
        if (capacityPerMinute <= 0) {
            return false;
        }
        TokenBucket bucket = buckets.computeIfAbsent(key, k -> new TokenBucket(capacityPerMinute));
        return bucket.tryConsume(capacityPerMinute);
    }

    private boolean tryConsumeDaily(String key, int limit) {
        if (limit <= 0) {
            return false;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        DailyCounter counter = dailyCounters.compute(key, (k, existing) -> {
            if (existing == null || !existing.date.equals(today)) {
                return new DailyCounter(today);
            }
            return existing;
        });
        return counter.count.incrementAndGet() <= limit;
    }

    private static final class TokenBucket {
        private final ReentrantLock lock = new ReentrantLock();
        private double tokens;
        private long lastRefillNanos;

        TokenBucket(int initialCapacity) {
            this.tokens = initialCapacity;
            this.lastRefillNanos = System.nanoTime();
        }

        boolean tryConsume(int capacityPerMinute) {
            lock.lock();
            try {
                long now = System.nanoTime();
                double elapsedMinutes = (now - lastRefillNanos) / 60_000_000_000.0;
                if (elapsedMinutes > 0) {
                    tokens = Math.min(capacityPerMinute, tokens + elapsedMinutes * capacityPerMinute);
                    lastRefillNanos = now;
                }
                if (tokens >= 1.0) {
                    tokens -= 1.0;
                    return true;
                }
                return false;
            } finally {
                lock.unlock();
            }
        }
    }

    private static final class DailyCounter {
        final LocalDate date;
        final AtomicInteger count = new AtomicInteger(0);

        DailyCounter(LocalDate date) {
            this.date = date;
        }
    }
}
