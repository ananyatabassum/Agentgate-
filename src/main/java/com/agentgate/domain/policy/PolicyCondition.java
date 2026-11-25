package com.agentgate.domain.policy;

/**
 * Single argument predicate inside a PolicyRule.
 */
public record PolicyCondition(
        String field,
        ConditionOperator operator,
        Object value
) {
}
