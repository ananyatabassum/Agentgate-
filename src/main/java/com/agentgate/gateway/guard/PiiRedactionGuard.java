package com.agentgate.gateway.guard;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.gateway.command.ToolInvocationResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Post-call guard #1: Redacts PII in tool output payloads according to agent ClearanceLevel (FR5).
 */
@Component
@Order(10)
public class PiiRedactionGuard implements PostCallGuard {

    private final List<RedactionStrategy> strategies;

    public PiiRedactionGuard(List<RedactionStrategy> strategies) {
        this.strategies = strategies;
    }

    @Override
    public String name() {
        return "PiiRedactionGuard";
    }

    @Override
    public ToolInvocationResult process(GuardContext context, ToolInvocationResult result) {
        if (!result.success() || result.data() == null) {
            return result;
        }
        ClearanceLevel clearance = context.getCommand().getClearanceLevel();
        List<RedactionStrategy> activeStrategies = strategies.stream()
                .filter(s -> s.appliesTo(clearance))
                .toList();
        if (activeStrategies.isEmpty()) {
            return result;
        }
        Object sanitized = redactObject(result.data(), activeStrategies);
        return result.withData(sanitized);
    }

    private Object redactObject(Object value, List<RedactionStrategy> activeStrategies) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            String current = str;
            for (RedactionStrategy strategy : activeStrategies) {
                current = strategy.redact(current);
            }
            return current;
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> copy.put(k, redactObject(v, activeStrategies)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(redactObject(item, activeStrategies));
            }
            return copy;
        }
        return value;
    }
}
