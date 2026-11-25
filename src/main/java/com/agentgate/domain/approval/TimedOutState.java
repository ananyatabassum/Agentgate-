package com.agentgate.domain.approval;

public class TimedOutState implements ApprovalState {
    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.TIMED_OUT;
    }
}
