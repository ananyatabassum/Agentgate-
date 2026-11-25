package com.agentgate.domain.approval;

import java.time.Instant;

public class PendingState implements ApprovalState {

    @Override
    public ApprovalStatus status() {
        return ApprovalStatus.PENDING;
    }

    @Override
    public ApprovalState approve(ApprovalRequest request, String approverId, String comment) {
        request.setStatus(ApprovalStatus.APPROVED);
        request.setApproverId(approverId);
        request.setApproverComment(comment);
        request.setResolvedAt(Instant.now());
        return new ApprovedState();
    }

    @Override
    public ApprovalState editAndApprove(ApprovalRequest request, String approverId, String editedArgsJson, String comment) {
        request.setStatus(ApprovalStatus.EDITED_AND_APPROVED);
        request.setApproverId(approverId);
        request.setEffectiveArgsJson(editedArgsJson);
        request.setApproverComment(comment);
        request.setResolvedAt(Instant.now());
        return new EditedAndApprovedState();
    }

    @Override
    public ApprovalState reject(ApprovalRequest request, String approverId, String comment) {
        request.setStatus(ApprovalStatus.REJECTED);
        request.setApproverId(approverId);
        request.setApproverComment(comment);
        request.setResolvedAt(Instant.now());
        return new RejectedState();
    }

    @Override
    public ApprovalState timeout(ApprovalRequest request) {
        request.setStatus(ApprovalStatus.TIMED_OUT);
        request.setApproverId("SYSTEM_SWEEPER");
        request.setApproverComment("Approval request timed out");
        request.setResolvedAt(Instant.now());
        return new TimedOutState();
    }

    @Override
    public ApprovalState cancelByKillSwitch(ApprovalRequest request, String reason) {
        request.setStatus(ApprovalStatus.CANCELLED_BY_KILLSWITCH);
        request.setApproverId("KILL_SWITCH");
        request.setApproverComment(reason != null ? reason : "Cancelled due to active kill switch");
        request.setResolvedAt(Instant.now());
        return new CancelledByKillSwitchState();
    }
}
