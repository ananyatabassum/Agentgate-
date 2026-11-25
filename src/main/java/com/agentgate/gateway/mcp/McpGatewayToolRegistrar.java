package com.agentgate.gateway.mcp;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.events.ToolHealthChangedEvent;
import com.agentgate.events.ToolRegistryChangedEvent;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentIdentity;
import com.agentgate.security.AgentIdentityExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Synchronizes RegisteredTool definitions and Resilience4j circuit breaker state transitions
 * with Spring AI's McpSyncServer SSE endpoint (FR1, FR10).
 */
@Component
public class McpGatewayToolRegistrar {

    private static final Logger log = LoggerFactory.getLogger(McpGatewayToolRegistrar.class);

    private final ObjectProvider<McpSyncServer> mcpSyncServerProvider;
    private final RegisteredToolRepository toolRepository;
    private final ToolVisibilityService visibilityService;
    private final GovernedToolProxy governedToolProxy;
    private final AgentIdentityExtractor identityExtractor;
    private final ObjectMapper objectMapper;

    public McpGatewayToolRegistrar(
            ObjectProvider<McpSyncServer> mcpSyncServerProvider,
            RegisteredToolRepository toolRepository,
            ToolVisibilityService visibilityService,
            GovernedToolProxy governedToolProxy,
            AgentIdentityExtractor identityExtractor,
            ObjectMapper objectMapper
    ) {
        this.mcpSyncServerProvider = mcpSyncServerProvider;
        this.toolRepository = toolRepository;
        this.visibilityService = visibilityService;
        this.governedToolProxy = governedToolProxy;
        this.identityExtractor = identityExtractor;
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerAllHealthyTools() {
        McpSyncServer server = mcpSyncServerProvider.getIfAvailable();
        if (server == null) {
            return;
        }
        for (RegisteredTool tool : visibilityService.getAllHealthyTools()) {
            safeAddTool(server, tool);
        }
    }

    @EventListener
    public void onToolRegistryChanged(ToolRegistryChangedEvent event) {
        McpSyncServer server = mcpSyncServerProvider.getIfAvailable();
        if (server == null) {
            return;
        }
        toolRepository.findByName(event.getToolName()).ifPresent(tool -> {
            safeRemoveTool(server, tool.getName());
            if (tool.isEnabled()) {
                safeAddTool(server, tool);
            }
            server.notifyToolsListChanged();
        });
    }

    @EventListener
    public void onToolHealthChanged(ToolHealthChangedEvent event) {
        McpSyncServer server = mcpSyncServerProvider.getIfAvailable();
        if (server == null) {
            return;
        }
        CircuitBreaker.State state = event.getNewState();
        if (state == CircuitBreaker.State.OPEN || state == CircuitBreaker.State.FORCED_OPEN) {
            safeRemoveTool(server, event.getToolName());
            server.notifyToolsListChanged();
            log.info("Removed unhealthy tool={} from McpSyncServer (state={})", event.getToolName(), state);
        } else if (state == CircuitBreaker.State.HALF_OPEN || state == CircuitBreaker.State.CLOSED) {
            toolRepository.findByName(event.getToolName())
                    .filter(RegisteredTool::isEnabled)
                    .ifPresent(tool -> {
                        safeAddTool(server, tool);
                        server.notifyToolsListChanged();
                        log.info("Restored healthy tool={} to McpSyncServer (state={})", event.getToolName(), state);
                    });
        }
    }

    private void safeAddTool(McpSyncServer server, RegisteredTool tool) {
        try {
            safeRemoveTool(server, tool.getName());
            McpSchema.Tool mcpTool = new McpSchema.Tool(
                    tool.getName(),
                    tool.getDescription(),
                    tool.getInputSchemaJson()
            );
            McpServerFeatures.SyncToolSpecification spec = new McpServerFeatures.SyncToolSpecification(
                    mcpTool,
                    (exchange, args) -> invokeViaProxy(tool.getName(), args)
            );
            server.addTool(spec);
        } catch (Exception ex) {
            log.warn("Could not register MCP tool {}: {}", tool.getName(), ex.getMessage());
        }
    }

    private void safeRemoveTool(McpSyncServer server, String toolName) {
        try {
            server.removeTool(toolName);
        } catch (Exception ignored) {
            // Tool was not registered yet
        }
    }

    private McpSchema.CallToolResult invokeViaProxy(String toolName, Map<String, Object> arguments) {
        AgentIdentity identity = identityExtractor.extract(SecurityContextHolder.getContext().getAuthentication(), null);
        ToolCallCommand command = new ToolCallCommand(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                identity.agentId(),
                identity.endUserId(),
                identity.clearanceLevel(),
                toolName,
                arguments,
                Instant.now()
        );
        ToolInvocationResult result = governedToolProxy.invoke(command);
        try {
            String json = objectMapper.writeValueAsString(result);
            return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(json)), !result.success());
        } catch (Exception ex) {
            return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(result.message())), !result.success());
        }
    }
}
