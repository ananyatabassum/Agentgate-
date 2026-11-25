package com.agentgate.gateway.adapter;

import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;

/**
 * Adapter Pattern contract normalizing downstream MCP servers and OpenAPI REST services.
 */
public interface DownstreamToolAdapter {

    boolean supports(ToolType toolType);

    ToolInvocationResult invoke(RegisteredTool tool, ToolCallCommand command);
}
