package com.agentgate.gateway.policy;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.events.PolicyChangedEvent;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Decorator wrapping DatabasePolicyStore with:
 * 1. Sub-10s hot-reload Caffeine cache (invalidated immediately on PolicyChangedEvent).
 * 2. 5-minute fail-safe degradation during DB outages: MEDIUM/HIGH fail closed immediately,
 *    while LOW risk tools continue serving from last-known cached policies for up to 5 minutes (QA4).
 */
@Component
@Primary
public class FailSafeCachingPolicyRepository implements PolicyStore {

    private static final Logger log = LoggerFactory.getLogger(FailSafeCachingPolicyRepository.class);
    private static final String SNAPSHOT_KEY = "active_policy_snapshot";

    private final PolicyStore delegate;
    private final AgentGateProperties properties;
    private volatile Clock clock;
    private final Cache<String, PolicySnapshot> shortTtlCache;
    private final AtomicReference<CachedFallback> lastKnownGood = new AtomicReference<>();

    public record CachedFallback(PolicySnapshot snapshot, Instant fetchedAt) {
    }

    public FailSafeCachingPolicyRepository(
            @Qualifier("databasePolicyStore") PolicyStore delegate,
            AgentGateProperties properties,
            Clock clock
    ) {
        this.delegate = delegate;
        this.properties = properties;
        this.clock = clock;
        this.shortTtlCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, properties.getPolicy().getCacheTtlSeconds())))
                .build();
    }

    @Override
    public PolicySnapshot loadActiveSnapshot(RiskLevel riskLevel) {
        PolicySnapshot cached = shortTtlCache.getIfPresent(SNAPSHOT_KEY);
        if (cached != null) {
            return cached;
        }
        try {
            PolicySnapshot fresh = delegate.loadActiveSnapshot(riskLevel);
            shortTtlCache.put(SNAPSHOT_KEY, fresh);
            lastKnownGood.set(new CachedFallback(fresh, clock.instant()));
            return fresh;
        } catch (RuntimeException ex) {
            log.warn("Primary policy store unavailable (riskLevel={}): {}", riskLevel, ex.getMessage());
            if (riskLevel == RiskLevel.MEDIUM || riskLevel == RiskLevel.HIGH) {
                throw new PolicyUnavailableException(
                        "Primary policy store outage: failing closed for " + riskLevel + " risk tool", ex);
            }
            CachedFallback fallback = lastKnownGood.get();
            if (fallback == null) {
                throw new PolicyUnavailableException("No cached fallback policy snapshot available", ex);
            }
            Duration age = Duration.between(fallback.fetchedAt(), clock.instant());
            long maxSeconds = properties.getPolicy().getFailsafeWindowSeconds();
            if (age.getSeconds() > maxSeconds) {
                throw new PolicyUnavailableException(
                        "Fail-safe 5-minute window expired (" + age.getSeconds() + "s > " + maxSeconds + "s)", ex);
            }
            return fallback.snapshot();
        }
    }

    @EventListener
    public void onPolicyChanged(PolicyChangedEvent event) {
        invalidateCache();
    }

    public void invalidateCache() {
        shortTtlCache.invalidateAll();
    }

    public void setClock(Clock clock) {
        this.clock = clock;
    }

    @Configuration
    static class ClockConfig {
        @Bean
        public Clock systemClock() {
            return Clock.systemUTC();
        }
    }
}
