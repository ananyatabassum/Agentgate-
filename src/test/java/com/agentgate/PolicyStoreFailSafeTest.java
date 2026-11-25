package com.agentgate;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.policy.FailSafeCachingPolicyRepository;
import com.agentgate.gateway.policy.PolicyDecision;
import com.agentgate.gateway.policy.PolicyEngine;
import com.agentgate.gateway.policy.PolicyStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA4 Fail-Safe Availability Verification:
 * When primary policy repository throws DB outage exception:
 * - MEDIUM and HIGH risk tools immediately fail closed (DENY).
 * - LOW risk tools continue serving using cached last-known policies for up to 5 minutes,
 *   then fail closed after 5 minutes.
 */
@SpringBootTest
@ActiveProfiles("test")
class PolicyStoreFailSafeTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private List<com.agentgate.gateway.policy.PolicyConditionEvaluator> evaluators;

    @Test
    void mediumAndHighFailClosedImmediatelyWhileLowServesUpTo5Minutes() {
        AtomicBoolean dbDown = new AtomicBoolean(false);
        AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-11-25T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };

        PolicyRule allowAll = new PolicyRule();
        allowAll.setRuleId("RULE-QA4-ALLOW-ALL");
        allowAll.setVersion(1);
        allowAll.setPriority(100);
        allowAll.setEffect(PolicyEffect.ALLOW);
        allowAll.setMode(PolicyMode.ENFORCED);
        allowAll.setAgentId("qa4-bot");
        allowAll.setToolName("*");
        allowAll.setConditionsJson("[]");
        allowAll.setActive(true);

        PolicyStore flakyPrimary = riskLevel -> {
            if (dbDown.get()) {
                throw new DataAccessResourceFailureException("Simulated PostgreSQL outage");
            }
            return new PolicyStore.PolicySnapshot(List.of(allowAll), 1);
        };

        AgentGateProperties props = new AgentGateProperties();
        props.getPolicy().setCacheTtlSeconds(1);
        props.getPolicy().setFailsafeWindowSeconds(300);

        FailSafeCachingPolicyRepository failSafeRepo =
                new FailSafeCachingPolicyRepository(flakyPrimary, props, mutableClock);
        PolicyEngine engine = new PolicyEngine(failSafeRepo, objectMapper, evaluators);

        ToolCallCommand cmd = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "qa4-bot", "cust-1", ClearanceLevel.STANDARD, "any_tool", Map.of(), Instant.now());

        // 1. Healthy DB: populate last-known-good snapshot
        assertThat(engine.evaluate(cmd, RiskLevel.LOW).effect()).isEqualTo(PolicyEffect.ALLOW);

        // 2. Simulate DB outage + invalidate short-TTL cache
        dbDown.set(true);
        failSafeRepo.invalidateCache();

        // MEDIUM & HIGH risk tools fail closed immediately
        PolicyDecision medDecision = engine.evaluate(cmd, RiskLevel.MEDIUM);
        PolicyDecision highDecision = engine.evaluate(cmd, RiskLevel.HIGH);
        assertThat(medDecision.effect()).isEqualTo(PolicyEffect.DENY);
        assertThat(highDecision.effect()).isEqualTo(PolicyEffect.DENY);

        // LOW risk tool works at +4m59s (299s <= 300s)
        currentInstant.set(Instant.parse("2026-11-25T10:04:59Z"));
        PolicyDecision lowWithinWindow = engine.evaluate(cmd, RiskLevel.LOW);
        assertThat(lowWithinWindow.effect()).isEqualTo(PolicyEffect.ALLOW);

        // LOW risk tool fails closed after 5 minutes (+5m01s = 301s > 300s)
        currentInstant.set(Instant.parse("2026-11-25T10:05:01Z"));
        PolicyDecision lowAfterWindow = engine.evaluate(cmd, RiskLevel.LOW);
        assertThat(lowAfterWindow.effect()).isEqualTo(PolicyEffect.DENY);
    }
}
