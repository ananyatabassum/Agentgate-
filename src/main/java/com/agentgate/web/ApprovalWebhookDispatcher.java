package com.agentgate.web;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.approval.ApprovalRequest;
import com.agentgate.events.ApprovalRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * Observer dispatching outbound webhook notifications when human approval is requested (FR4).
 */
@Component
public class ApprovalWebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ApprovalWebhookDispatcher.class);

    private final AgentGateProperties properties;
    private final RestClient restClient = RestClient.create();

    public ApprovalWebhookDispatcher(AgentGateProperties properties) {
        this.properties = properties;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onApprovalRequested(ApprovalRequestedEvent event) {
        String webhookUrl = properties.getApproval().getWebhookUrl();
        if (webhookUrl == null || webhookUrl.isBlank()) {
            return;
        }
        ApprovalRequest req = event.getApprovalRequest();
        Thread.ofVirtual().start(() -> {
            try {
                restClient.post()
                        .uri(webhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of(
                                "event", "APPROVAL_REQUESTED",
                                "approvalId", req.getApprovalId(),
                                "agentId", req.getAgentId(),
                                "endUserId", req.getEndUserId() != null ? req.getEndUserId() : "",
                                "toolName", req.getToolName(),
                                "expiresAt", req.getExpiresAt().toString()
                        ))
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception ex) {
                log.warn("Webhook dispatch failed for approvalId={}: {}", req.getApprovalId(), ex.getMessage());
            }
        });
    }
}
