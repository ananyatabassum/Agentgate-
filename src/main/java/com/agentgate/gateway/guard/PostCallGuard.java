package com.agentgate.gateway.guard;

import com.agentgate.gateway.command.ToolInvocationResult;

/**
 * Chain of Responsibility contract for post-invocation response sanitization and truncation.
 */
public interface PostCallGuard {

    String name();

    ToolInvocationResult process(GuardContext context, ToolInvocationResult result);
}
