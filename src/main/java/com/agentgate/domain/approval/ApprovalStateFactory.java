package com.agentgate.domain.approval;

public final class ApprovalStateFactory {

    private ApprovalStateFactory() {
    }

    public static ApprovalState fromStatus(ApprovalStatus status) {
        return switch (status) {
            case PENDING -> new PendingState();
            case APPROVED -> new ApprovedState();
            case EDITED_AND_APPROVED -> new EditedAndApprovedState();
            case REJECTED -> new RejectedState();
            case TIMED_OUT -> new TimedOutState();
            case CANCELLED_BY_KILLSWITCH -> new CancelledByKillSwitchState();
        };
    }
}
