package com.agentgate.web;

import com.agentgate.domain.approval.ApprovalRequest;
import com.agentgate.domain.approval.ApprovalService;
import com.agentgate.domain.approval.ApprovalStatus;
import com.agentgate.domain.approval.IllegalApprovalTransitionException;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.security.AgentIdentity;
import com.agentgate.security.AgentIdentityExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
public class ApprovalAdminController {

    private final ApprovalService approvalService;
    private final AgentIdentityExtractor identityExtractor;
    private final ObjectMapper objectMapper;

    public ApprovalAdminController(
            ApprovalService approvalService,
            AgentIdentityExtractor identityExtractor,
            ObjectMapper objectMapper
    ) {
        this.approvalService = approvalService;
        this.identityExtractor = identityExtractor;
        this.objectMapper = objectMapper;
    }

    public record ApprovalDecisionRequest(String comment) {
    }

    public record EditApprovalRequest(Map<String, Object> arguments, String comment) {
    }

    public record AgentApprovalStatusResponse(
            String approvalId,
            ApprovalStatus status,
            String toolName,
            String agentId,
            String approverId,
            String approverComment,
            Instant resolvedAt,
            Object executionResult
    ) {
    }

    @GetMapping("/api/admin/approvals")
    public List<ApprovalRequest> listApprovals() {
        return approvalService.listAll();
    }

    @GetMapping("/api/admin/approvals/{approvalId}")
    public ApprovalRequest getApproval(@PathVariable String approvalId) {
        return approvalService.getByApprovalId(approvalId);
    }

    @PostMapping("/api/admin/approvals/{approvalId}/approve")
    public ResponseEntity<?> approve(
            @PathVariable String approvalId,
            @RequestBody(required = false) ApprovalDecisionRequest body,
            Authentication authentication
    ) {
        try {
            String actor = authentication != null ? authentication.getName() : "admin";
            String comment = body != null ? body.comment() : null;
            ToolInvocationResult result = approvalService.approve(approvalId, actor, comment);
            return ResponseEntity.ok(result);
        } catch (IllegalApprovalTransitionException ex) {
            return ResponseEntity.status(409).body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/api/admin/approvals/{approvalId}/edit")
    public ResponseEntity<?> editAndApprove(
            @PathVariable String approvalId,
            @RequestBody EditApprovalRequest body,
            Authentication authentication
    ) {
        try {
            String actor = authentication != null ? authentication.getName() : "admin";
            ToolInvocationResult result = approvalService.editAndApprove(
                    approvalId, actor, body.arguments(), body.comment());
            return ResponseEntity.ok(result);
        } catch (IllegalApprovalTransitionException ex) {
            return ResponseEntity.status(409).body(Map.of("error", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/api/admin/approvals/{approvalId}/reject")
    public ResponseEntity<?> reject(
            @PathVariable String approvalId,
            @RequestBody(required = false) ApprovalDecisionRequest body,
            Authentication authentication
    ) {
        try {
            String actor = authentication != null ? authentication.getName() : "admin";
            String comment = body != null ? body.comment() : null;
            return ResponseEntity.ok(approvalService.reject(approvalId, actor, comment));
        } catch (IllegalApprovalTransitionException ex) {
            return ResponseEntity.status(409).body(Map.of("error", ex.getMessage()));
        }
    }

    /**
     * Agent-facing polling endpoint protected by the /mcp/** OAuth2 Resource Server chain.
     * Verifies caller agent ownership and returns a structured approval + execution outcome.
     */
    @GetMapping("/mcp/approvals/{approvalId}")
    public ResponseEntity<?> pollApprovalStatus(
            @PathVariable String approvalId,
            Authentication authentication,
            HttpServletRequest request
    ) {
        ApprovalRequest req = approvalService.getByApprovalId(approvalId);
        AgentIdentity identity = identityExtractor.extract(authentication, request);
        if (!req.getAgentId().equals(identity.agentId())) {
            return ResponseEntity.status(403).body(Map.of("error", "Approval request does not belong to calling agent"));
        }
        Object parsedExecution = null;
        if (req.getExecutionResultJson() != null && !req.getExecutionResultJson().isBlank()) {
            try {
                parsedExecution = objectMapper.readValue(req.getExecutionResultJson(), Object.class);
            } catch (Exception ignored) {
                parsedExecution = req.getExecutionResultJson();
            }
        }
        return ResponseEntity.ok(new AgentApprovalStatusResponse(
                req.getApprovalId(),
                req.getStatus(),
                req.getToolName(),
                req.getAgentId(),
                req.getApproverId(),
                req.getApproverComment(),
                req.getResolvedAt(),
                parsedExecution
        ));
    }
}
