package com.agentgate.gateway.adapter;

public class DownstreamInvocationException extends RuntimeException {
    public DownstreamInvocationException(String message) {
        super(message);
    }

    public DownstreamInvocationException(String message, Throwable cause) {
        super(message, cause);
    }
}
