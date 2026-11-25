package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.gateway.command.ToolCallCommand;

/**
 * Strategy Pattern contract for evaluating a PolicyCondition against a ToolCallCommand.
 */
public interface PolicyConditionEvaluator {

    ConditionOperator operator();

    boolean matches(PolicyCondition condition, ToolCallCommand command);
}
