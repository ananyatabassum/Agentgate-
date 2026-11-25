package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.tool.RiskLevel;

import java.util.List;

/**
 * Abstraction for loading active policy snapshots (decorated by FailSafeCachingPolicyRepository).
 */
public interface PolicyStore {

    record PolicySnapshot(List<PolicyRule> rules, int version) {
    }

    PolicySnapshot loadActiveSnapshot(RiskLevel riskLevel);
}
