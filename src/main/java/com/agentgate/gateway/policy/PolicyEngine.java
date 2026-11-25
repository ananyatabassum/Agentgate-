package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.mcp.ToolVisibilityService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Default-Deny Policy Engine implementing Strategy dispatch for PolicyConditionEvaluators.
 * Precedence: DENY > REQUIRE_APPROVAL > ALLOW > DEFAULT_DENY.
 */
@Service
public class PolicyEngine implements ToolVisibilityService.AgentToolVisibilityFilter {

    private final PolicyStore policyStore;
    private final ObjectMapper objectMapper;
    private final Map<ConditionOperator, PolicyConditionEvaluator> evaluators;

    public PolicyEngine(
            PolicyStore policyStore,
            ObjectMapper objectMapper,
            List<PolicyConditionEvaluator> evaluatorList
    ) {
        this.policyStore = policyStore;
        this.objectMapper = objectMapper;
        this.evaluators = new EnumMap<>(ConditionOperator.class);
        for (PolicyConditionEvaluator evaluator : evaluatorList) {
            this.evaluators.put(evaluator.operator(), evaluator);
        }
    }

    public PolicyDecision evaluate(ToolCallCommand command, RiskLevel riskLevel) {
        PolicyStore.PolicySnapshot snapshot;
        try {
            snapshot = policyStore.loadActiveSnapshot(riskLevel);
        } catch (PolicyUnavailableException ex) {
            return new PolicyDecision(
                    PolicyEffect.DENY,
                    "POLICY_STORE_FAIL_CLOSED",
                    0,
                    PolicyMode.ENFORCED,
                    false,
                    ex.getMessage()
            );
        }
        return evaluateAgainstRules(command, snapshot.rules(), snapshot.version());
    }

    public PolicyDecision evaluateAgainstRules(ToolCallCommand command, List<PolicyRule> rules, int policyVersion) {
        List<PolicyRule> matching = rules.stream()
                .filter(PolicyRule::isActive)
                .filter(rule -> matchesTarget(rule.getAgentId(), command.getAgentId()))
                .filter(rule -> matchesTarget(rule.getToolName(), command.getToolName()))
                .filter(rule -> allConditionsMatch(rule, command))
                .sorted(Comparator
                        .comparingInt((PolicyRule r) -> precedenceRank(r.getEffect())).reversed()
                        .thenComparing(Comparator.comparingInt(PolicyRule::getPriority).reversed()))
                .toList();

        if (matching.isEmpty()) {
            return new PolicyDecision(
                    PolicyEffect.DENY,
                    "DEFAULT_DENY",
                    policyVersion,
                    PolicyMode.ENFORCED,
                    false,
                    "No matching policy rule found; default-deny applied"
            );
        }

        PolicyRule winner = matching.get(0);
        if (winner.getMode() == PolicyMode.DRY_RUN
                && (winner.getEffect() == PolicyEffect.DENY || winner.getEffect() == PolicyEffect.REQUIRE_APPROVAL)) {
            return new PolicyDecision(
                    PolicyEffect.ALLOW,
                    winner.getRuleId(),
                    policyVersion,
                    PolicyMode.DRY_RUN,
                    true,
                    "DRY_RUN rule " + winner.getRuleId() + " WOULD_BLOCK (" + winner.getEffect() + ") — execution allowed"
            );
        }

        String explanation = "Matched rule " + winner.getRuleId() + " (" + winner.getEffect() + ")";
        return new PolicyDecision(
                winner.getEffect(),
                winner.getRuleId(),
                policyVersion,
                winner.getMode(),
                false,
                explanation
        );
    }

    @Override
    public boolean isToolPotentiallyPermitted(String agentId, RegisteredTool tool) {
        try {
            PolicyStore.PolicySnapshot snapshot = policyStore.loadActiveSnapshot(tool.getRiskLevel());
            List<PolicyRule> matching = snapshot.rules().stream()
                    .filter(PolicyRule::isActive)
                    .filter(r -> matchesTarget(r.getAgentId(), agentId))
                    .filter(r -> matchesTarget(r.getToolName(), tool.getName()))
                    .toList();
            boolean unconditionallyDenied = matching.stream()
                    .anyMatch(r -> r.getEffect() == PolicyEffect.DENY
                            && r.getMode() == PolicyMode.ENFORCED
                            && (r.getConditionsJson() == null || r.getConditionsJson().isBlank() || "[]".equals(r.getConditionsJson().trim())));
            if (unconditionallyDenied) {
                return false;
            }
            return matching.stream()
                    .anyMatch(r -> r.getEffect() == PolicyEffect.ALLOW || r.getEffect() == PolicyEffect.REQUIRE_APPROVAL);
        } catch (PolicyUnavailableException ex) {
            return false;
        }
    }

    private int precedenceRank(PolicyEffect effect) {
        return switch (effect) {
            case DENY -> 3;
            case REQUIRE_APPROVAL -> 2;
            case ALLOW -> 1;
        };
    }

    private boolean matchesTarget(String pattern, String actual) {
        if (pattern == null || pattern.isBlank()) {
            return false;
        }
        return "*".equals(pattern.trim()) || pattern.trim().equals(actual);
    }

    private boolean allConditionsMatch(PolicyRule rule, ToolCallCommand command) {
        String json = rule.getConditionsJson();
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return true;
        }
        try {
            List<PolicyCondition> conditions = objectMapper.readValue(json, new TypeReference<>() {});
            for (PolicyCondition condition : conditions) {
                PolicyConditionEvaluator evaluator = evaluators.get(condition.operator());
                if (evaluator == null || !evaluator.matches(condition, command)) {
                    return false;
                }
            }
            return true;
        } catch (Exception ex) {
            // Malformed conditions fail closed
            return false;
        }
    }
}
