package com.agentgate.events;

import org.springframework.context.ApplicationEvent;

public class ToolRegistryChangedEvent extends ApplicationEvent {

    private final String toolName;

    public ToolRegistryChangedEvent(Object source, String toolName) {
        super(source);
        this.toolName = toolName;
    }

    public String getToolName() {
        return toolName;
    }
}
