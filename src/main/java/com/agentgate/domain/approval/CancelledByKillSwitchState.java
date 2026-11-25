package com.agentgate.domain.approval;

public class CancelledByKillSwitchState implements ApprovalState {
    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.CANCELLED_BY_KILLSWITCH;
    }
}
