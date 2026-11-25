package com.agentgate.gateway.adapter;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Adapter invoking downstream MCP servers via JSON-RPC 2.0 `tools/call`.
 */
@Component
public class McpDownstreamAdapter implements DownstreamToolAdapter {

    private static final Logger log = LoggerFactory.getLogger(McpDownstreamAdapter.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public McpDownstreamAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public boolean supports(ToolType toolType) {
        return toolType == ToolType.MCP;
    }

    @Override
    public ToolInvocationResult invoke(RegisteredTool tool, ToolCallCommand command) {
        long start = System.currentTimeMillis();
        String endpoint = tool.getEndpointUrl();
        if (endpoint == null || endpoint.isBlank()) {
            throw new DownstreamInvocationException("MCP tool " + tool.getName() + " has no downstream endpointUrl configured");
        }

        String targetToolName = (tool.getDownstreamToolName() != null && !tool.getDownstreamToolName().isBlank())
                ? tool.getDownstreamToolName()
                : tool.getName();

        Map<String, Object> rpcRequest = Map.of(
                "jsonrpc", "2.0",
                "id", UUID.randomUUID().toString(),
                "method", "tools/call",
                "params", Map.of(
                        "name", targetToolName,
                        "arguments", command.getEffectiveArgs()
                )
        );

        try {
            RestClient.RequestBodySpec spec = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON);
            if (command.getTraceId() != null) {
                spec.header("X-Trace-Id", command.getTraceId());
            }
            String rawResponse = spec.body(rpcRequest).retrieve().body(String.class);
            long latency = System.currentTimeMillis() - start;
            if (rawResponse == null || rawResponse.isBlank()) {
                return ToolInvocationResult.success(Map.of("status", "ok"), command.getTraceId(), latency);
            }
            Map<String, Object> rpcResponse = objectMapper.readValue(rawResponse, new TypeReference<>() {});
            if (rpcResponse.containsKey("error") && rpcResponse.get("error") != null) {
                throw new DownstreamInvocationException("Downstream MCP returned error: " + rpcResponse.get("error"));
            }
            Object result = rpcResponse.getOrDefault("result", rpcResponse);
            return ToolInvocationResult.success(result, command.getTraceId(), latency);
        } catch (DownstreamInvocationException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("MCP downstream error traceId={} tool={} err={}", command.getTraceId(), tool.getName(), ex.getMessage());
            throw new DownstreamInvocationException("MCP downstream call failed for " + tool.getName() + ": " + ex.getMessage(), ex);
        }
    }
}
