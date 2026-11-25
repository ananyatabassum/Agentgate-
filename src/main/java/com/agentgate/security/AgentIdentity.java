package com.agentgate.security;

import com.agentgate.domain.agent.ClearanceLevel;

import java.util.Set;

/**
 * Resolved identity of the calling AI agent and optional delegated end-user.
 */
public record AgentIdentity(
        String agentId,
        String endUserId,
        ClearanceLevel clearanceLevel,
        Set<String> scopes
) {
}
