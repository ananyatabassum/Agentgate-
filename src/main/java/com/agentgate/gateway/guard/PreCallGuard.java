package com.agentgate.gateway.guard;

/**
 * Chain of Responsibility contract for pre-invocation governance checks.
 */
public interface PreCallGuard {

    String name();

    void check(GuardContext context);
}
