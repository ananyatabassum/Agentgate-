package com.agentgate.gateway.policy;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.guard.GuardContext;
import com.agentgate.gateway.guard.GuardStepTrace;
import com.agentgate.gateway.guard.SchemaValidationGuard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Policy Playground simulator (FR9): runs dry-run policy & schema validation without side effects.
 */
@Service
public class PolicyPlaygroundService {

    private final PolicyEngine policyEngine;
    private final PolicyStore policyStore;
    private final RegisteredToolRepository toolRepository;
    private final SchemaValidationGuard schemaValidationGuard;
    private final ObjectMapper objectMapper;
    private final YAMLMapper yamlMapper = new YAMLMapper();

    public PolicyPlaygroundService(
            PolicyEngine policyEngine,
            PolicyStore policyStore,
            RegisteredToolRepository toolRepository,
            SchemaValidationGuard schemaValidationGuard,
            ObjectMapper objectMapper
    ) {
        this.policyEngine = policyEngine;
        this.policyStore = policyStore;
        this.toolRepository = toolRepository;
        this.schemaValidationGuard = schemaValidationGuard;
        this.objectMapper = objectMapper;
    }

    public record PlaygroundRequest(
            String agentId,
            String endUserId,
            String toolName,
            Map<String, Object> arguments,
            String draftPolicyYamlOrJson
    ) {
    }

    public record PlaygroundResponse(
            String decision,
            String matchedRuleId,
            int ruleVersion,
            String explanation,
            List<GuardStepTrace> guardTrace
    ) {
    }

    public PlaygroundResponse simulate(PlaygroundRequest req) {
        ToolCallCommand command = new ToolCallCommand(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                req.agentId(),
                req.endUserId(),
                ClearanceLevel.STANDARD,
                req.toolName(),
                req.arguments(),
                Instant.now()
        );

        List<GuardStepTrace> traces = new ArrayList<>();
        RegisteredTool tool = toolRepository.findByName(req.toolName()).orElse(null);
        RiskLevel riskLevel = tool != null ? tool.getRiskLevel() : RiskLevel.MEDIUM;

        if (tool != null) {
            GuardContext ctx = new GuardContext(command, tool, true);
            schemaValidationGuard.check(ctx);
            traces.addAll(ctx.getTraces());
            if (ctx.isShortCircuited()) {
                return new PlaygroundResponse(
                        "DENY",
                        "SCHEMA_VALIDATION_FAILED",
                        0,
                        ctx.getShortCircuitResult().message(),
                        traces
                );
            }
        } else {
            traces.add(new GuardStepTrace("SchemaValidationGuard", true, "Skipped (tool not registered; simulating policy only)"));
        }

        PolicyDecision decision;
        if (req.draftPolicyYamlOrJson() != null && !req.draftPolicyYamlOrJson().isBlank()) {
            List<PolicyRule> draftRules = parseDraftRules(req.draftPolicyYamlOrJson());
            decision = policyEngine.evaluateAgainstRules(command, draftRules, 0);
        } else {
            PolicyStore.PolicySnapshot snapshot = policyStore.loadActiveSnapshot(riskLevel);
            decision = policyEngine.evaluateAgainstRules(command, snapshot.rules(), snapshot.version());
        }

        String finalDecision = decision.dryRunWouldBlock()
                ? "WOULD_BLOCK"
                : (decision.effect() == PolicyEffect.ALLOW && riskLevel == RiskLevel.HIGH
                ? "REQUIRE_APPROVAL"
                : decision.effect().name());

        traces.add(new GuardStepTrace(
                "PolicyEvaluationGuard",
                decision.effect() == PolicyEffect.ALLOW,
                decision.explanation()
        ));

        return new PlaygroundResponse(
                finalDecision,
                decision.matchedRuleId(),
                decision.policyVersion(),
                decision.explanation(),
                traces
        );
    }

    private List<PolicyRule> parseDraftRules(String raw) {
        try {
            String trimmed = raw.trim();
            JsonNode root = (trimmed.startsWith("{") || trimmed.startsWith("["))
                    ? objectMapper.readTree(trimmed)
                    : yamlMapper.readTree(trimmed);

            List<PolicyRule> result = new ArrayList<>();
            if (root.isArray()) {
                for (JsonNode node : root) {
                    result.add(nodeToRule(node));
                }
            } else {
                result.add(nodeToRule(root));
            }
            return result;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid draftPolicyYamlOrJson: " + ex.getMessage(), ex);
        }
    }

    private PolicyRule nodeToRule(JsonNode node) throws Exception {
        PolicyRule rule = new PolicyRule();
        rule.setRuleId(node.path("ruleId").asText("DRAFT-RULE"));
        rule.setVersion(node.path("version").asInt(0));
        rule.setPriority(node.path("priority").asInt(100));
        rule.setEffect(PolicyEffect.valueOf(node.path("effect").asText("DENY").toUpperCase()));
        rule.setMode(PolicyMode.valueOf(node.path("mode").asText("ENFORCED").toUpperCase()));
        rule.setAgentId(node.path("agentId").asText("*"));
        rule.setToolName(node.path("toolName").asText("*"));
        rule.setActive(true);

        JsonNode condNode = node.get("conditions");
        if (condNode != null && condNode.isArray()) {
            List<PolicyCondition> conditions = new ArrayList<>();
            for (JsonNode c : condNode) {
                conditions.add(objectMapper.treeToValue(c, PolicyCondition.class));
            }
            rule.setConditionsJson(objectMapper.writeValueAsString(conditions));
        } else {
            rule.setConditionsJson("[]");
        }
        return rule;
    }
}
