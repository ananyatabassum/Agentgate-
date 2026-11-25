package com.agentgate.gateway.mcp;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentIdentity;
import com.agentgate.security.AgentIdentityExtractor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unified stateless MCP JSON-RPC 2.0 endpoint on POST /mcp/message (when ?sessionId is not provided).
 * Supports initialize, tools/list (filtered per agent policy & circuit breaker health), and tools/call
 * routed exclusively through GovernedToolProxy.
 */
@RestController
public class McpStatelessJsonRpcController {

    private final ToolVisibilityService visibilityService;
    private final GovernedToolProxy governedToolProxy;
    private final AgentIdentityExtractor identityExtractor;
    private final ObjectMapper objectMapper;

    public McpStatelessJsonRpcController(
            ToolVisibilityService visibilityService,
            GovernedToolProxy governedToolProxy,
            AgentIdentityExtractor identityExtractor,
            ObjectMapper objectMapper
    ) {
        this.visibilityService = visibilityService;
        this.governedToolProxy = governedToolProxy;
        this.identityExtractor = identityExtractor;
        this.objectMapper = objectMapper;
    }

    @PostMapping(value = "/mcp/message", params = "!sessionId", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> handleRpc(
            @RequestBody Map<String, Object> requestBody,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        Object id = requestBody.get("id");
        String method = String.valueOf(requestBody.getOrDefault("method", ""));

        AgentIdentity identity;
        try {
            identity = identityExtractor.extract(authentication, servletRequest);
        } catch (SecurityException ex) {
            return ResponseEntity.status(403).body(rpcError(id, -32001, ex.getMessage()));
        }

        return switch (method) {
            case "initialize" -> ResponseEntity.ok(rpcResult(id, Map.of(
                    "protocolVersion", "2024-11-05",
                    "serverInfo", Map.of("name", "agentgate-gateway", "version", "1.0.0"),
                    "capabilities", Map.of("tools", Map.of("listChanged", true))
            )));
            case "tools/list" -> ResponseEntity.ok(handleToolsList(id, identity));
            case "tools/call" -> ResponseEntity.ok(handleToolsCall(id, requestBody, identity));
            default -> ResponseEntity.badRequest().body(rpcError(id, -32601, "Unsupported MCP method: " + method));
        };
    }

    private Map<String, Object> handleToolsList(Object id, AgentIdentity identity) {
        List<RegisteredTool> visibleTools = visibilityService.getHealthyToolsForAgent(identity.agentId());
        List<Map<String, Object>> mcpTools = visibleTools.stream().map(tool -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", tool.getName());
            entry.put("description", tool.getDescription());
            entry.put("inputSchema", parseSchema(tool.getInputSchemaJson()));
            entry.put("x-riskLevel", tool.getRiskLevel().name());
            entry.put("x-operationType", tool.getOperationType().name());
            return entry;
        }).toList();
        return rpcResult(id, Map.of("tools", mcpTools));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> handleToolsCall(Object id, Map<String, Object> requestBody, AgentIdentity identity) {
        Object paramsObj = requestBody.get("params");
        if (!(paramsObj instanceof Map<?, ?> paramsMap)) {
            return rpcError(id, -32602, "Missing params object");
        }
        Object nameObj = paramsMap.get("name");
        if (nameObj == null || String.valueOf(nameObj).isBlank()) {
            return rpcError(id, -32602, "Missing tool name in params");
        }
        String toolName = String.valueOf(nameObj);
        Map<String, Object> arguments = paramsMap.get("arguments") instanceof Map<?, ?> argMap
                ? new LinkedHashMap<>((Map<String, Object>) argMap)
                : new LinkedHashMap<>();

        String traceId = UUID.randomUUID().toString();
        ToolCallCommand command = new ToolCallCommand(
                UUID.randomUUID().toString(),
                traceId,
                identity.agentId(),
                identity.endUserId(),
                identity.clearanceLevel(),
                toolName,
                arguments,
                Instant.now()
        );

        ToolInvocationResult result = governedToolProxy.invoke(command);
        String textJson;
        try {
            textJson = objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            textJson = String.valueOf(result.message());
        }

        Map<String, Object> callResult = new LinkedHashMap<>();
        callResult.put("content", List.of(Map.of("type", "text", "text", textJson)));
        callResult.put("isError", !result.success());
        callResult.put("outcome", result.outcome().name());
        callResult.put("traceId", result.traceId());
        if (result.approvalId() != null) {
            callResult.put("approvalId", result.approvalId());
        }
        if (result.data() != null) {
            callResult.put("structuredContent", result.data());
        }
        return rpcResult(id, callResult);
    }

    private Map<String, Object> parseSchema(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of("type", "object", "properties", Map.of());
        }
    }

    private Map<String, Object> rpcResult(Object id, Object result) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("jsonrpc", "2.0");
        resp.put("id", id);
        resp.put("result", result);
        return resp;
    }

    private Map<String, Object> rpcError(Object id, int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("jsonrpc", "2.0");
        resp.put("id", id);
        resp.put("error", Map.of("code", code, "message", message));
        return resp;
    }
}
