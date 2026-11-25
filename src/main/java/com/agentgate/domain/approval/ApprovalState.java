package com.agentgate.domain.approval;

/**
 * State Pattern contract governing valid transitions on an ApprovalRequest.
 */
public interface ApprovalState {

    ApprovalStatus status();

    default ApprovalState approve(ApprovalRequest request, String approverId, String comment) {
        throw new IllegalApprovalTransitionException(
                "Cannot approve request " + request.getApprovalId() + " in state " + status());
    }

    default ApprovalState editAndApprove(ApprovalRequest request, String approverId, String editedArgsJson, String comment) {
        throw new IllegalApprovalTransitionException(
                "Cannot edit and approve request " + request.getApprovalId() + " in state " + status());
    }

    default ApprovalState reject(ApprovalRequest request, String approverId, String comment) {
        throw new IllegalApprovalTransitionException(
                "Cannot reject request " + request.getApprovalId() + " in state " + status());
    }

    default ApprovalState timeout(ApprovalRequest request) {
        throw new IllegalApprovalTransitionException(
                "Cannot time out request " + request.getApprovalId() + " in state " + status());
    }

    default ApprovalState cancelByKillSwitch(ApprovalRequest request, String reason) {
        throw new IllegalApprovalTransitionException(
                "Cannot cancel request " + request.getApprovalId() + " by kill switch in state " + status());
    }
}
