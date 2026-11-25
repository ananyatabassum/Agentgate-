package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.policy.PolicyRuleRepository;
import com.agentgate.domain.policy.PolicyVersion;
import com.agentgate.domain.policy.PolicyVersionRepository;
import com.agentgate.domain.tool.RiskLevel;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Primary database-backed PolicyStore reading directly from JPA repositories.
 */
@Component("databasePolicyStore")
public class DatabasePolicyStore implements PolicyStore {

    private final PolicyRuleRepository ruleRepository;
    private final PolicyVersionRepository versionRepository;

    public DatabasePolicyStore(PolicyRuleRepository ruleRepository, PolicyVersionRepository versionRepository) {
        this.ruleRepository = ruleRepository;
        this.versionRepository = versionRepository;
    }

    @Override
    public PolicySnapshot loadActiveSnapshot(RiskLevel riskLevel) {
        List<PolicyRule> rules = ruleRepository.findAllByActiveTrueOrderByPriorityDescIdAsc();
        int version = versionRepository.findTopByActiveTrueOrderByVersionNumberDesc()
                .map(PolicyVersion::getVersionNumber)
                .orElse(1);
        return new PolicySnapshot(rules, version);
    }
}
