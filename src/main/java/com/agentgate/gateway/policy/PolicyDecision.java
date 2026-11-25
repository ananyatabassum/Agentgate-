package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;

public record PolicyDecision(
        PolicyEffect effect,
        String matchedRuleId,
        int policyVersion,
        PolicyMode policyMode,
        boolean dryRunWouldBlock,
        String explanation
) {
}
