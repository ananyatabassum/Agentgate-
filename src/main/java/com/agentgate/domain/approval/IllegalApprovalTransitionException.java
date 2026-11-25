package com.agentgate.domain.approval;

public class IllegalApprovalTransitionException extends RuntimeException {
    public IllegalApprovalTransitionException(String message) {
        super(message);
    }
}
