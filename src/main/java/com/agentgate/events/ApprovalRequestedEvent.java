package com.agentgate.events;

import com.agentgate.domain.approval.ApprovalRequest;
import org.springframework.context.ApplicationEvent;

public class ApprovalRequestedEvent extends ApplicationEvent {

    private final ApprovalRequest approvalRequest;

    public ApprovalRequestedEvent(Object source, ApprovalRequest approvalRequest) {
        super(source);
        this.approvalRequest = approvalRequest;
    }

    public ApprovalRequest getApprovalRequest() {
        return approvalRequest;
    }
}
