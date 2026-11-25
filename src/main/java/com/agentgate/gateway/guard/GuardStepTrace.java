package com.agentgate.gateway.guard;

public record GuardStepTrace(
        String guardName,
        boolean passed,
        String detail
) {
}
