package com.agentgate.events;

import com.agentgate.domain.killswitch.KillSwitchScope;
import org.springframework.context.ApplicationEvent;

public class KillSwitchActivatedEvent extends ApplicationEvent {

    private final KillSwitchScope scope;
    private final String targetValue;
    private final String reason;

    public KillSwitchActivatedEvent(Object source, KillSwitchScope scope, String targetValue, String reason) {
        super(source);
        this.scope = scope;
        this.targetValue = targetValue;
        this.reason = reason;
    }

    public KillSwitchScope getScope() {
        return scope;
    }

    public String getTargetValue() {
        return targetValue;
    }

    public String getReason() {
        return reason;
    }
}
