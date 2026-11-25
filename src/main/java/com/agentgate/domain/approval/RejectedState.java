package com.agentgate.domain.approval;

public class RejectedState implements ApprovalState {
    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.REJECTED;
    }
}
