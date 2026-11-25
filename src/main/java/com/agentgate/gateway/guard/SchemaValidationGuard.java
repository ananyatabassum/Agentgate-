package com.agentgate.gateway.guard;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pre-call guard #2: Validates tool arguments against the tool's JSON Schema (Draft-07 / 2020-12) (FR5).
 */
@Component
@Order(20)
public class SchemaValidationGuard implements PreCallGuard {

    private final ObjectMapper objectMapper;
    private final JsonSchemaFactory schemaFactory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);
    private final Cache<String, JsonSchema> schemaCache = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    public SchemaValidationGuard(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "SchemaValidationGuard";
    }

    @Override
    public void check(GuardContext context) {
        String schemaJson = context.getTool().getInputSchemaJson();
        if (schemaJson == null || schemaJson.isBlank()) {
            context.addTrace(name(), true, "No schema defined");
            return;
        }
        try {
            String cacheKey = context.getTool().getName() + ":" + schemaJson.hashCode();
            JsonSchema schema = schemaCache.get(cacheKey, k -> schemaFactory.getSchema(schemaJson));
            JsonNode argsNode = objectMapper.valueToTree(context.getCommand().getEffectiveArgs());
            Set<ValidationMessage> errors = schema.validate(argsNode);

            if (!errors.isEmpty()) {
                String details = errors.stream()
                        .map(ValidationMessage::getMessage)
                        .collect(Collectors.joining("; "));
                String msg = "Argument JSON Schema validation failed: " + details;
                context.addTrace(name(), false, msg);
                context.shortCircuit(ToolInvocationResult.blocked(
                        AuditOutcome.VALIDATION_FAILED,
                        msg,
                        context.getCommand().getTraceId(),
                        0L
                ));
                return;
            }
            context.addTrace(name(), true, "Arguments matched JSON schema");
        } catch (Exception ex) {
            String msg = "Schema validation error: " + ex.getMessage();
            context.addTrace(name(), false, msg);
            context.shortCircuit(ToolInvocationResult.blocked(
                    AuditOutcome.VALIDATION_FAILED,
                    msg,
                    context.getCommand().getTraceId(),
                    0L
            ));
        }
    }
}
