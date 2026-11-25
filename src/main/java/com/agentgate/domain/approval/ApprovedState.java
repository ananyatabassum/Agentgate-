package com.agentgate.domain.approval;

public class ApprovedState implements ApprovalState {
    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.APPROVED;
    }
}
