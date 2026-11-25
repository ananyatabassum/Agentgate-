package com.agentgate.gateway.guard;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Post-call guard #2: Truncates oversized tool responses exceeding max-response-bytes (FR5).
 */
@Component
@Order(20)
public class PayloadTruncationGuard implements PostCallGuard {

    public static final String TRUNCATION_NOTICE = "\n[TRUNCATED: output exceeded maximum allowed size]";

    private final AgentGateProperties properties;
    private final ObjectMapper objectMapper;

    public PayloadTruncationGuard(AgentGateProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "PayloadTruncationGuard";
    }

    @Override
    public ToolInvocationResult process(GuardContext context, ToolInvocationResult result) {
        if (!result.success() || result.data() == null) {
            return result;
        }
        int maxBytes = properties.getGuard().getMaxResponseBytes();
        String serialized;
        try {
            serialized = (result.data() instanceof String s)
                    ? s
                    : objectMapper.writeValueAsString(result.data());
        } catch (Exception ex) {
            serialized = String.valueOf(result.data());
        }

        byte[] utf8 = serialized.getBytes(StandardCharsets.UTF_8);
        if (utf8.length <= maxBytes) {
            return result;
        }

        int sliceLen = Math.max(0, maxBytes);
        String truncated = new String(utf8, 0, sliceLen, StandardCharsets.UTF_8) + TRUNCATION_NOTICE;
        return result.withData(truncated);
    }
}
