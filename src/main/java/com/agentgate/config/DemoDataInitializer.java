package com.agentgate.config;

import com.agentgate.domain.agent.AgentProfileRepository;
import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.approval.ApprovalRequest;
import com.agentgate.domain.approval.ApprovalRequestRepository;
import com.agentgate.domain.approval.ApprovalStatus;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.AuditRecordRepository;
import com.agentgate.domain.audit.AuditTrailService;
import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.events.ToolCallCompletedEvent;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.security.AgentService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Seeds realistic AgentGate demo fixtures on first startup outside the test profile.
 */
@Component
@Profile("!test")
public class DemoDataInitializer implements CommandLineRunner {

    private final AgentProfileRepository agentRepository;
    private final RegisteredToolRepository toolRepository;
    private final ApprovalRequestRepository approvalRepository;
    private final AuditRecordRepository auditRepository;
    private final AgentService agentService;
    private final ToolRegistryService toolRegistryService;
    private final PolicyManagementService policyManagementService;
    private final AuditTrailService auditTrailService;

    public DemoDataInitializer(
            AgentProfileRepository agentRepository,
            RegisteredToolRepository toolRepository,
            ApprovalRequestRepository approvalRepository,
            AuditRecordRepository auditRepository,
            AgentService agentService,
            ToolRegistryService toolRegistryService,
            PolicyManagementService policyManagementService,
            AuditTrailService auditTrailService
    ) {
        this.agentRepository = agentRepository;
        this.toolRepository = toolRepository;
        this.approvalRepository = approvalRepository;
        this.auditRepository = auditRepository;
        this.agentService = agentService;
        this.toolRegistryService = toolRegistryService;
        this.policyManagementService = policyManagementService;
        this.auditTrailService = auditTrailService;
    }

    @Override
    public void run(String... args) {
        if (agentRepository.count() > 0 || toolRepository.count() > 0) {
            return;
        }

        agentService.registerOrUpdate("support-bot-1", "Customer Support Bot", "support-secret",
                ClearanceLevel.RESTRICTED, 60, 1000, 20, true);
        agentService.registerOrUpdate("finance-bot-1", "Treasury Finance Bot", "finance-secret",
                ClearanceLevel.STANDARD, 30, 500, 10, true);

        RegisteredTool getOrder = new RegisteredTool();
        getOrder.setName("get_order");
        getOrder.setDescription("Read customer order status and shipping summary");
        getOrder.setToolType(ToolType.REST);
        getOrder.setRiskLevel(RiskLevel.LOW);
        getOrder.setOperationType(OperationType.READ);
        getOrder.setOwningTeam("orders");
        getOrder.setHttpMethod("GET");
        getOrder.setEndpointUrl("http://localhost:9999/orders/{orderId}");
        getOrder.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\"},\"customerId\":{\"type\":\"string\"}},\"required\":[\"orderId\"]}");
        toolRegistryService.registerOrUpdate(getOrder);

        RegisteredTool issueRefund = new RegisteredTool();
        issueRefund.setName("issue_refund");
        issueRefund.setDescription("Issue customer refund in BDT (max 2,000 BDT autonomous)");
        issueRefund.setToolType(ToolType.REST);
        issueRefund.setRiskLevel(RiskLevel.MEDIUM);
        issueRefund.setOperationType(OperationType.WRITE);
        issueRefund.setOwningTeam("payments");
        issueRefund.setHttpMethod("POST");
        issueRefund.setEndpointUrl("http://localhost:9999/refunds");
        issueRefund.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"amount\":{\"type\":\"number\",\"minimum\":1},\"customerId\":{\"type\":\"string\"},\"reason\":{\"type\":\"string\"}},\"required\":[\"amount\",\"customerId\"]}");
        toolRegistryService.registerOrUpdate(issueRefund);

        RegisteredTool wireTransfer = new RegisteredTool();
        wireTransfer.setName("wire_transfer");
        wireTransfer.setDescription("Initiate high-value BDT settlement wire transfer");
        wireTransfer.setToolType(ToolType.REST);
        wireTransfer.setRiskLevel(RiskLevel.HIGH);
        wireTransfer.setOperationType(OperationType.WRITE);
        wireTransfer.setOwningTeam("treasury");
        wireTransfer.setHttpMethod("POST");
        wireTransfer.setEndpointUrl("http://localhost:9999/wire");
        wireTransfer.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"amount\":{\"type\":\"number\",\"minimum\":1},\"beneficiary\":{\"type\":\"string\"}},\"required\":[\"amount\",\"beneficiary\"]}");
        toolRegistryService.registerOrUpdate(wireTransfer);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-ORDER-READ", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "support-bot-1", "get_order",
                List.of(new PolicyCondition("customerId", ConditionOperator.EQUALS_END_USER, "$endUser.id")),
                "Allow support-bot-1 to read orders belonging to the delegated end-user", true), "bootstrap");

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-REFUND-2000", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "support-bot-1", "issue_refund",
                List.of(
                        new PolicyCondition("amount", ConditionOperator.LTE, 2000),
                        new PolicyCondition("customerId", ConditionOperator.EQUALS_END_USER, "$endUser.id")
                ),
                "Allow autonomous refund <= 2,000 BDT for matching customer", true), "bootstrap");

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-WIRE-APPROVAL", 100, PolicyEffect.REQUIRE_APPROVAL, PolicyMode.ENFORCED,
                "finance-bot-1", "wire_transfer",
                List.of(),
                "Require human approval for all wire transfers", true), "bootstrap");

        if (approvalRepository.count() == 0) {
            ApprovalRequest sample = new ApprovalRequest();
            sample.setApprovalId(UUID.randomUUID().toString());
            sample.setCallId(UUID.randomUUID().toString());
            sample.setTraceId(UUID.randomUUID().toString());
            sample.setAgentId("finance-bot-1");
            sample.setEndUserId("cfo-office");
            sample.setToolName("wire_transfer");
            sample.setOriginalArgsJson("{\"amount\":45000,\"beneficiary\":\"Dhaka-Vendor-01\"}");
            sample.setEffectiveArgsJson("{\"amount\":45000,\"beneficiary\":\"Dhaka-Vendor-01\"}");
            sample.setPolicyRuleId("RULE-WIRE-APPROVAL");
            sample.setPolicyVersion(policyManagementService.currentVersionNumber());
            sample.setStatus(ApprovalStatus.PENDING);
            sample.setExpiresAt(Instant.now().plusSeconds(3600));
            approvalRepository.save(sample);
        }

        if (auditRepository.count() == 0) {
            auditTrailService.recordEvent(new ToolCallCompletedEvent(
                    this, UUID.randomUUID().toString(), Instant.now().truncatedTo(ChronoUnit.MILLIS),
                    "support-bot-1", "cust-101", "get_order",
                    Map.of("orderId", "ORD-1001", "customerId", "cust-101"),
                    "RULE-ORDER-READ", 1, PolicyMode.ENFORCED,
                    null, null, null, AuditOutcome.ALLOWED, 8L, "Matched rule RULE-ORDER-READ (ALLOW)"
            ));
            auditTrailService.recordEvent(new ToolCallCompletedEvent(
                    this, UUID.randomUUID().toString(), Instant.now().truncatedTo(ChronoUnit.MILLIS),
                    "support-bot-1", "cust-101", "issue_refund",
                    Map.of("amount", 12500, "customerId", "cust-101"),
                    "DEFAULT_DENY", 2, PolicyMode.ENFORCED,
                    null, null, null, AuditOutcome.DENIED, 3L, "Refund exceeded 2000 BDT ceiling; default-deny applied"
            ));
        }
    }
}
