package com.agentgate;

import com.agentgate.domain.approval.ApprovalRequest;
import com.agentgate.domain.approval.ApprovalRequestRepository;
import com.agentgate.domain.approval.ApprovalStatus;
import com.agentgate.domain.approval.IllegalApprovalTransitionException;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.policy.PolicyRule;
import com.agentgate.domain.policy.PolicyRuleRepository;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RegisteredToolRepository;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class Milestone1DomainTest {

    @Autowired
    private RegisteredToolRepository toolRepository;

    @Autowired
    private PolicyRuleRepository policyRuleRepository;

    @Autowired
    private ApprovalRequestRepository approvalRequestRepository;

    @Test
    void contextLoadsAndPersistsCoreEntities() {
        RegisteredTool tool = new RegisteredTool();
        tool.setName("m1_test_tool_" + UUID.randomUUID().toString().substring(0, 6));
        tool.setDescription("Test refund tool");
        tool.setToolType(ToolType.REST);
        tool.setRiskLevel(RiskLevel.HIGH);
        tool.setOperationType(OperationType.WRITE);
        tool.setOwningTeam("payments");
        tool.setInputSchemaJson("{\"type\":\"object\"}");
        RegisteredTool savedTool = toolRepository.save(tool);
        assertThat(savedTool.getId()).isNotNull();

        PolicyRule rule = new PolicyRule();
        rule.setRuleId("RULE-M1-" + UUID.randomUUID().toString().substring(0, 6));
        rule.setEffect(PolicyEffect.REQUIRE_APPROVAL);
        rule.setMode(PolicyMode.ENFORCED);
        rule.setAgentId("agent-1");
        rule.setToolName(savedTool.getName());
        PolicyRule savedRule = policyRuleRepository.save(rule);
        assertThat(savedRule.getId()).isNotNull();

        ApprovalRequest req = new ApprovalRequest();
        req.setApprovalId(UUID.randomUUID().toString());
        req.setCallId(UUID.randomUUID().toString());
        req.setTraceId(UUID.randomUUID().toString());
        req.setAgentId("agent-1");
        req.setToolName(savedTool.getName());
        req.setOriginalArgsJson("{\"amount\":5000}");
        req.setEffectiveArgsJson("{\"amount\":5000}");
        req.setPolicyVersion(1);
        req.setExpiresAt(Instant.now().plusSeconds(300));
        req.approve("reviewer-1", "Looks valid");
        ApprovalRequest savedReq = approvalRequestRepository.save(req);
        assertThat(savedReq.getStatus()).isEqualTo(ApprovalStatus.APPROVED);

        assertThatThrownBy(() -> savedReq.reject("reviewer-2", "Too late"))
                .isInstanceOf(IllegalApprovalTransitionException.class);
    }
}
