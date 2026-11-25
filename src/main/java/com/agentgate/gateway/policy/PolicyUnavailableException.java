package com.agentgate.gateway.policy;

public class PolicyUnavailableException extends RuntimeException {
    public PolicyUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
