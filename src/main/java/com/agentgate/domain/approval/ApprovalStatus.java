package com.agentgate.domain.approval;

public enum ApprovalStatus {
    PENDING,
    APPROVED,
    EDITED_AND_APPROVED,
    REJECTED,
    TIMED_OUT,
    CANCELLED_BY_KILLSWITCH
}
