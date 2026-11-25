package com.agentgate.events;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.context.ApplicationEvent;

public class ToolHealthChangedEvent extends ApplicationEvent {

    private final String toolName;
    private final CircuitBreaker.State newState;

    public ToolHealthChangedEvent(Object source, String toolName, CircuitBreaker.State newState) {
        super(source);
        this.toolName = toolName;
        this.newState = newState;
    }

    public String getToolName() {
        return toolName;
    }

    public CircuitBreaker.State getNewState() {
        return newState;
    }
}
