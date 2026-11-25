package com.agentgate.gateway.guard;

import com.agentgate.domain.agent.ClearanceLevel;

/**
 * Strategy Pattern contract for PII redaction rules applied post-invocation (FR5).
 */
public interface RedactionStrategy {

    boolean appliesTo(ClearanceLevel clearanceLevel);

    String redact(String input);
}
