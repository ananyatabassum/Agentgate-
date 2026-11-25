package com.agentgate.domain.approval;

public class EditedAndApprovedState implements ApprovalState {
    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.EDITED_AND_APPROVED;
    }
}
