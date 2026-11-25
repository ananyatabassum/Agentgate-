package com.agentgate.events;

import org.springframework.context.ApplicationEvent;

public class LimitBreachedEvent extends ApplicationEvent {

    private final String agentId;
    private final String toolName;
    private final String limitType;
    private final String detail;

    public LimitBreachedEvent(Object source, String agentId, String toolName, String limitType, String detail) {
        super(source);
        this.agentId = agentId;
        this.toolName = toolName;
        this.limitType = limitType;
        this.detail = detail;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getLimitType() {
        return limitType;
    }

    public String getDetail() {
        return detail;
    }
}
