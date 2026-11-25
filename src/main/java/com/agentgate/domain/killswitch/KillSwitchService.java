package com.agentgate.domain.killswitch;

import com.agentgate.events.KillSwitchActivatedEvent;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class KillSwitchService {

    private static final String ACTIVE_KEY = "active";
    private final KillSwitchRuleRepository repository;
    private final ApplicationEventPublisher eventPublisher;
    private final Cache<String, List<KillSwitchRule>> activeCache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(10))
            .build();

    public KillSwitchService(KillSwitchRuleRepository repository, ApplicationEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    public List<KillSwitchRule> findActive() {
        return activeCache.get(ACTIVE_KEY, k -> repository.findAllByActiveTrueOrderByActivatedAtDesc());
    }

    @Transactional
    public KillSwitchRule activate(KillSwitchScope scope, String targetValue, String reason, String actor) {
        String normalizedTarget = scope == KillSwitchScope.ALL_WRITE ? "ALL_WRITE" : targetValue;
        if (normalizedTarget == null || normalizedTarget.isBlank()) {
            throw new IllegalArgumentException("targetValue is required for scope " + scope);
        }

        KillSwitchRule rule = repository.findFirstByScopeAndTargetValueAndActiveTrue(scope, normalizedTarget)
                .orElseGet(KillSwitchRule::new);
        rule.setScope(scope);
        rule.setTargetValue(normalizedTarget);
        rule.setActive(true);
        rule.setReason(reason != null ? reason : "Emergency kill switch activated");
        rule.setActivatedBy(actor != null ? actor : "admin");
        rule.setActivatedAt(Instant.now());
        rule.setDeactivatedAt(null);

        KillSwitchRule saved = repository.save(rule);
        activeCache.invalidateAll();
        eventPublisher.publishEvent(new KillSwitchActivatedEvent(this, scope, normalizedTarget, saved.getReason()));
        return saved;
    }

    @Transactional
    public void deactivate(Long id) {
        KillSwitchRule rule = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("KillSwitch rule not found: " + id));
        rule.setActive(false);
        rule.setDeactivatedAt(Instant.now());
        repository.save(rule);
        activeCache.invalidateAll();
    }

    @Transactional
    public void deactivateByTarget(KillSwitchScope scope, String targetValue) {
        String normalizedTarget = scope == KillSwitchScope.ALL_WRITE ? "ALL_WRITE" : targetValue;
        repository.findFirstByScopeAndTargetValueAndActiveTrue(scope, normalizedTarget).ifPresent(rule -> {
            rule.setActive(false);
            rule.setDeactivatedAt(Instant.now());
            repository.save(rule);
            activeCache.invalidateAll();
        });
    }
}
