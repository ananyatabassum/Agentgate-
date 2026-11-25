package com.agentgate.events;

import org.springframework.context.ApplicationEvent;

public class PolicyChangedEvent extends ApplicationEvent {

    private final int versionNumber;

    public PolicyChangedEvent(Object source, int versionNumber) {
        super(source);
        this.versionNumber = versionNumber;
    }

    public int getVersionNumber() {
        return versionNumber;
    }
}
