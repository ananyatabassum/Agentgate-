package com.agentgate.domain.approval;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.agent.AgentProfileRepository;
import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.events.ApprovalRequestedEvent;
import com.agentgate.events.KillSwitchActivatedEvent;
import com.agentgate.events.ToolCallCompletedEvent;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.guard.GuardContext;
import com.agentgate.gateway.guard.HumanApprovalGuard;
import com.agentgate.gateway.guard.SchemaValidationGuard;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates Human-in-the-Loop approvals using the ApprovalState pattern,
 * scheduled timeout sweeper, kill switch cascade cancellation, and re-validated argument edits (FR4, FR8).
 */
@Service
public class ApprovalService implements HumanApprovalGuard.ApprovalGateHandler {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    private final ApprovalRequestRepository approvalRepository;
    private final RegisteredToolRepository toolRepository;
    private final AgentProfileRepository agentProfileRepository;
    private final SchemaValidationGuard schemaValidationGuard;
    private final GovernedToolProxy governedToolProxy;
    private final AgentGateProperties properties;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper canonicalObjectMapper;

    public ApprovalService(
            ApprovalRequestRepository approvalRepository,
            RegisteredToolRepository toolRepository,
            AgentProfileRepository agentProfileRepository,
            SchemaValidationGuard schemaValidationGuard,
            @Lazy GovernedToolProxy governedToolProxy,
            AgentGateProperties properties,
            ApplicationEventPublisher eventPublisher,
            @Qualifier("canonicalObjectMapper") ObjectMapper canonicalObjectMapper
    ) {
        this.approvalRepository = approvalRepository;
        this.toolRepository = toolRepository;
        this.agentProfileRepository = agentProfileRepository;
        this.schemaValidationGuard = schemaValidationGuard;
        this.governedToolProxy = governedToolProxy;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
        this.canonicalObjectMapper = canonicalObjectMapper;
    }

    @Override
    @Transactional
    public ToolInvocationResult holdForApproval(RegisteredTool tool, ToolCallCommand command) {
        String approvalId = UUID.randomUUID().toString();
        String argsJson = toCanonicalJson(command.getEffectiveArgs());

        ApprovalRequest req = new ApprovalRequest();
        req.setApprovalId(approvalId);
        req.setCallId(command.getCallId());
        req.setTraceId(command.getTraceId());
        req.setAgentId(command.getAgentId());
        req.setEndUserId(command.getEndUserId());
        req.setToolName(tool.getName());
        req.setOriginalArgsJson(argsJson);
        req.setEffectiveArgsJson(argsJson);
        req.setPolicyRuleId(command.getPolicyRuleId());
        req.setPolicyVersion(command.getPolicyVersion());
        req.setStatus(ApprovalStatus.PENDING);
        req.setExpiresAt(Instant.now().plusSeconds(properties.getApproval().getTimeoutSeconds()));

        ApprovalRequest saved = approvalRepository.save(req);
        command.setApprovalId(approvalId);
        command.setApprovalStatus(ApprovalStatus.PENDING.name());

        eventPublisher.publishEvent(new ApprovalRequestedEvent(this, saved));
        return ToolInvocationResult.pendingApproval(
                approvalId,
                "Tool call '" + tool.getName() + "' requires human approval (approvalId=" + approvalId + ")",
                command.getTraceId(),
                0L
        );
    }

    public List<ApprovalRequest> listAll() {
        return approvalRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<ApprovalRequest> listPending() {
        return approvalRepository.findAllByStatusOrderByCreatedAtDesc(ApprovalStatus.PENDING);
    }

    public ApprovalRequest getByApprovalId(String approvalId) {
        return approvalRepository.findByApprovalId(approvalId)
                .orElseThrow(() -> new IllegalArgumentException("Approval request not found: " + approvalId));
    }

    @Transactional
    public ToolInvocationResult approve(String approvalId, String approverId, String comment) {
        ApprovalRequest req = getByApprovalId(approvalId);
        req.approve(approverId, comment);
        approvalRepository.save(req);
        return executeApprovedRequest(req);
    }

    @Transactional
    public ToolInvocationResult editAndApprove(
            String approvalId,
            String approverId,
            Map<String, Object> editedArgs,
            String comment
    ) {
        ApprovalRequest req = getByApprovalId(approvalId);
        RegisteredTool tool = toolRepository.findByName(req.getToolName())
                .orElseThrow(() -> new IllegalArgumentException("Tool not found: " + req.getToolName()));

        // Re-validate edited arguments against JSON Schema before transitioning state (FR4)
        ToolCallCommand validationCmd = new ToolCallCommand(
                req.getCallId(), req.getTraceId(), req.getAgentId(), req.getEndUserId(),
                ClearanceLevel.STANDARD, req.getToolName(), editedArgs, Instant.now());
        GuardContext validationCtx = new GuardContext(validationCmd, tool, true);
        schemaValidationGuard.check(validationCtx);
        if (validationCtx.isShortCircuited()) {
            throw new IllegalArgumentException(validationCtx.getShortCircuitResult().message());
        }

        String editedJson = toCanonicalJson(editedArgs);
        req.editAndApprove(approverId, editedJson, comment);
        approvalRepository.save(req);
        return executeApprovedRequest(req);
    }

    @Transactional
    public ApprovalRequest reject(String approvalId, String approverId, String comment) {
        ApprovalRequest req = getByApprovalId(approvalId);
        req.reject(approverId, comment);
        ApprovalRequest saved = approvalRepository.save(req);
        publishResolutionAudit(saved, AuditOutcome.APPROVAL_REJECTED,
                "Rejected by " + approverId + (comment != null ? ": " + comment : ""));
        return saved;
    }

    @Scheduled(fixedDelayString = "${agentgate.approval.sweeper-interval-ms:5000}")
    @Transactional
    public void sweepExpiredApprovals() {
        List<ApprovalRequest> expired = approvalRepository.findAllByStatusAndExpiresAtBefore(
                ApprovalStatus.PENDING, Instant.now());
        for (ApprovalRequest req : expired) {
            try {
                req.timeout();
                ApprovalRequest saved = approvalRepository.save(req);
                publishResolutionAudit(saved, AuditOutcome.APPROVAL_TIMED_OUT, "Approval timed out");
            } catch (Exception ex) {
                log.warn("Failed to time out approvalId={}: {}", req.getApprovalId(), ex.getMessage());
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onKillSwitchActivated(KillSwitchActivatedEvent event) {
        List<ApprovalRequest> toCancel = switch (event.getScope()) {
            case AGENT -> approvalRepository.findAllByStatusAndAgentId(ApprovalStatus.PENDING, event.getTargetValue());
            case TOOL -> approvalRepository.findAllByStatusAndToolName(ApprovalStatus.PENDING, event.getTargetValue());
            case ALL_WRITE -> {
                List<String> writeTools = toolRepository.findAll().stream()
                        .filter(t -> t.getOperationType() == OperationType.WRITE)
                        .map(RegisteredTool::getName)
                        .toList();
                yield writeTools.isEmpty()
                        ? List.of()
                        : approvalRepository.findAllByStatusAndToolNameIn(ApprovalStatus.PENDING, writeTools);
            }
        };
        for (ApprovalRequest req : toCancel) {
            req.cancelByKillSwitch(event.getReason());
            ApprovalRequest saved = approvalRepository.save(req);
            publishResolutionAudit(saved, AuditOutcome.KILL_SWITCHED,
                    "Cancelled by kill switch (" + event.getScope() + "): " + event.getReason());
        }
    }

    private ToolInvocationResult executeApprovedRequest(ApprovalRequest req) {
        RegisteredTool tool = toolRepository.findByName(req.getToolName())
                .orElseThrow(() -> new IllegalArgumentException("Tool not found: " + req.getToolName()));
        ClearanceLevel clearance = agentProfileRepository.findByAgentId(req.getAgentId())
                .map(AgentProfile::getClearanceLevel)
                .orElse(ClearanceLevel.STANDARD);

        Map<String, Object> effectiveArgs = fromJson(req.getEffectiveArgsJson());
        ToolCallCommand command = new ToolCallCommand(
                req.getCallId(),
                req.getTraceId(),
                req.getAgentId(),
                req.getEndUserId(),
                clearance,
                req.getToolName(),
                effectiveArgs,
                Instant.now()
        );
        command.setPolicyRuleId(req.getPolicyRuleId());
        command.setPolicyVersion(req.getPolicyVersion());
        command.setPolicyMode(PolicyMode.ENFORCED);
        command.setApprovalId(req.getApprovalId());
        command.setApproverId(req.getApproverId());
        command.setApprovalStatus(req.getStatus().name());

        ToolInvocationResult result = governedToolProxy.executeApproved(tool, command);
        req.setExecutionResultJson(toCanonicalJson(result));
        approvalRepository.save(req);
        return result;
    }

    private void publishResolutionAudit(ApprovalRequest req, AuditOutcome outcome, String explanation) {
        eventPublisher.publishEvent(new ToolCallCompletedEvent(
                this,
                req.getTraceId(),
                Instant.now().truncatedTo(ChronoUnit.MILLIS),
                req.getAgentId(),
                req.getEndUserId(),
                req.getToolName(),
                fromJson(req.getEffectiveArgsJson()),
                req.getPolicyRuleId(),
                req.getPolicyVersion(),
                PolicyMode.ENFORCED,
                req.getApprovalId(),
                req.getApproverId(),
                req.getStatus().name(),
                outcome,
                0L,
                explanation
        ));
    }

    private String toCanonicalJson(Object obj) {
        try {
            return canonicalObjectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Map<String, Object> fromJson(String json) {
        try {
            return canonicalObjectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
