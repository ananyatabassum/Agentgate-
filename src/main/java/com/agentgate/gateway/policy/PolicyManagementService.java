package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.policy.PolicyRuleRepository;
import com.agentgate.domain.policy.PolicyVersion;
import com.agentgate.domain.policy.PolicyVersionRepository;
import com.agentgate.events.PolicyChangedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PolicyManagementService {

    private final PolicyRuleRepository ruleRepository;
    private final PolicyVersionRepository versionRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public PolicyManagementService(
            PolicyRuleRepository ruleRepository,
            PolicyVersionRepository versionRepository,
            ApplicationEventPublisher eventPublisher,
            ObjectMapper objectMapper
    ) {
        this.ruleRepository = ruleRepository;
        this.versionRepository = versionRepository;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    public record UpsertRuleCommand(
            String ruleId,
            Integer priority,
            PolicyEffect effect,
            PolicyMode mode,
            String agentId,
            String toolName,
            List<PolicyCondition> conditions,
            String description,
            Boolean active
    ) {
    }

    public List<PolicyRule> listAllRules() {
        return ruleRepository.findAll();
    }

    public int currentVersionNumber() {
        return versionRepository.findTopByActiveTrueOrderByVersionNumberDesc()
                .map(PolicyVersion::getVersionNumber)
                .orElse(1);
    }

    @Transactional
    public PolicyRule upsertRule(UpsertRuleCommand cmd, String actor) {
        int nextVersion = versionRepository.findTopByOrderByVersionNumberDesc()
                .map(v -> v.getVersionNumber() + 1)
                .orElse(1);

        PolicyVersion pv = new PolicyVersion();
        pv.setVersionNumber(nextVersion);
        pv.setDescription("Updated rule " + cmd.ruleId());
        pv.setActive(true);
        pv.setCreatedBy(actor != null ? actor : "admin");
        versionRepository.save(pv);

        PolicyRule rule = ruleRepository.findByRuleId(cmd.ruleId()).orElseGet(PolicyRule::new);
        rule.setRuleId(cmd.ruleId());
        rule.setVersion(nextVersion);
        rule.setPriority(cmd.priority() != null ? cmd.priority() : 100);
        rule.setEffect(cmd.effect());
        rule.setMode(cmd.mode() != null ? cmd.mode() : PolicyMode.ENFORCED);
        rule.setAgentId(cmd.agentId());
        rule.setToolName(cmd.toolName());
        rule.setDescription(cmd.description());
        rule.setActive(cmd.active() == null || cmd.active());
        try {
            String condJson = cmd.conditions() != null ? objectMapper.writeValueAsString(cmd.conditions()) : "[]";
            rule.setConditionsJson(condJson);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid conditions JSON", ex);
        }

        PolicyRule saved = ruleRepository.save(rule);
        eventPublisher.publishEvent(new PolicyChangedEvent(this, nextVersion));
        return saved;
    }

    @Transactional
    public void deactivateRule(String ruleId, String actor) {
        PolicyRule rule = ruleRepository.findByRuleId(ruleId)
                .orElseThrow(() -> new IllegalArgumentException("Policy rule not found: " + ruleId));
        rule.setActive(false);
        ruleRepository.save(rule);

        int nextVersion = versionRepository.findTopByOrderByVersionNumberDesc()
                .map(v -> v.getVersionNumber() + 1)
                .orElse(1);
        PolicyVersion pv = new PolicyVersion();
        pv.setVersionNumber(nextVersion);
        pv.setDescription("Deactivated rule " + ruleId);
        pv.setActive(true);
        pv.setCreatedBy(actor != null ? actor : "admin");
        versionRepository.save(pv);

        eventPublisher.publishEvent(new PolicyChangedEvent(this, nextVersion));
    }
}
