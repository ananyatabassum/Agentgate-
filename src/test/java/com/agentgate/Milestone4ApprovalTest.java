package com.agentgate;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.approval.ApprovalRequest;
import com.agentgate.domain.approval.ApprovalRequestRepository;
import com.agentgate.domain.approval.ApprovalService;
import com.agentgate.domain.approval.ApprovalStatus;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.killswitch.KillSwitchService;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Milestone4ApprovalTest {

    private static HttpServer mockServer;
    private static int mockPort;
    private static final List<String> webhookPayloads = new CopyOnWriteArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private GovernedToolProxy proxy;

    @Autowired
    private AgentService agentService;

    @Autowired
    private ToolRegistryService toolRegistryService;

    @Autowired
    private PolicyManagementService policyManagementService;

    @Autowired
    private ApprovalService approvalService;

    @Autowired
    private ApprovalRequestRepository approvalRepository;

    @Autowired
    private KillSwitchService killSwitchService;

    @BeforeAll
    static void startMockServer() throws IOException {
        mockServer = HttpServer.create(new InetSocketAddress(0), 0);
        mockPort = mockServer.getAddress().getPort();

        mockServer.createContext("/wire-transfer", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            String reqBody = new String(reqBytes, StandardCharsets.UTF_8);
            String resp = "{\"executed\":true,\"received\":" + reqBody + "}";
            byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockServer.createContext("/webhook", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            webhookPayloads.add(new String(reqBytes, StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().close();
        });

        mockServer.start();
    }

    @DynamicPropertySource
    static void configureWebhook(DynamicPropertyRegistry registry) {
        registry.add("agentgate.approval.webhook-url", () -> "http://localhost:" + mockPort + "/webhook");
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:agentgate_m4;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
    }

    @AfterAll
    static void stopMockServer() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @BeforeEach
    void setupFixtures() {
        webhookPayloads.clear();
        agentService.registerOrUpdate("m4-finance-bot", "Finance Bot", "sec4",
                ClearanceLevel.STANDARD, 100, 1000, 50, true);

        RegisteredTool wireTool = new RegisteredTool();
        wireTool.setName("wire_transfer");
        wireTool.setDescription("High risk wire transfer");
        wireTool.setToolType(ToolType.REST);
        wireTool.setRiskLevel(RiskLevel.HIGH);
        wireTool.setOperationType(OperationType.WRITE);
        wireTool.setOwningTeam("finance");
        wireTool.setHttpMethod("POST");
        wireTool.setEndpointUrl("http://localhost:" + mockPort + "/wire-transfer");
        wireTool.setInputSchemaJson("""
                {
                  "type": "object",
                  "properties": {
                    "amount": { "type": "number", "minimum": 1, "maximum": 100000 },
                    "account": { "type": "string" }
                  },
                  "required": ["amount", "account"],
                  "additionalProperties": false
                }
                """);
        toolRegistryService.registerOrUpdate(wireTool);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M4-WIRE", 100, PolicyEffect.REQUIRE_APPROVAL, PolicyMode.ENFORCED,
                "m4-finance-bot", "wire_transfer", List.of(), "Require approval for wire transfer", true), "test");
    }

    @Test
    void approvalStateLifecycleWebhookEditValidationTimeoutAndKillSwitchCascade() throws Exception {
        String adminBasic = Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8));

        // 1. Trigger HIGH risk call -> PENDING + webhook emitted
        ToolInvocationResult pending1 = proxy.invoke(new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m4-finance-bot", "user-1", ClearanceLevel.STANDARD,
                "wire_transfer", Map.of("amount", 50000, "account", "AC-100"), Instant.now()));
        assertThat(pending1.success()).isFalse();
        assertThat(pending1.outcome()).isEqualTo(AuditOutcome.APPROVAL_PENDING);
        assertThat(pending1.approvalId()).isNotBlank();

        // Wait briefly for virtual thread webhook
        Thread.sleep(300);
        assertThat(webhookPayloads).anyMatch(p -> p.contains(pending1.approvalId()));

        // 2. Edit with INVALID schema (amount negative) -> 400 Bad Request, stays PENDING
        mockMvc.perform(post("/api/admin/approvals/" + pending1.approvalId() + "/edit")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "arguments", Map.of("amount", -50, "account", "AC-100"),
                                "comment", "Bad edit"
                        ))))
                .andExpect(status().isBadRequest());
        assertThat(approvalService.getByApprovalId(pending1.approvalId()).getStatus()).isEqualTo(ApprovalStatus.PENDING);

        // 3. Edit with VALID schema -> EDITED_AND_APPROVED and executed
        mockMvc.perform(post("/api/admin/approvals/" + pending1.approvalId() + "/edit")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "arguments", Map.of("amount", 25000, "account", "AC-100"),
                                "comment", "Reduced amount"
                        ))))
                .andExpect(status().isOk());
        ApprovalRequest edited = approvalService.getByApprovalId(pending1.approvalId());
        assertThat(edited.getStatus()).isEqualTo(ApprovalStatus.EDITED_AND_APPROVED);
        assertThat(edited.getExecutionResultJson()).contains("25000");

        // 3b. Calling agent polls /mcp/approvals/{id} with OAuth2 token and receives structured executionResult
        String botBasic = Base64.getEncoder().encodeToString("m4-finance-bot:sec4".getBytes(StandardCharsets.UTF_8));
        var tokenRes = mockMvc.perform(post("/oauth2/token")
                        .header("Authorization", "Basic " + botBasic)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("grant_type=client_credentials&scope=mcp:tools"))
                .andExpect(status().isOk())
                .andReturn();
        String botToken = objectMapper.readTree(tokenRes.getResponse().getContentAsString()).get("access_token").asText();
        var pollRes = mockMvc.perform(get("/mcp/approvals/" + pending1.approvalId())
                        .header("Authorization", "Bearer " + botToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(pollRes.getResponse().getContentAsString())
                .contains("EDITED_AND_APPROVED")
                .contains("25000");

        // 4. Illegal transition on already resolved request -> 409 Conflict
        mockMvc.perform(post("/api/admin/approvals/" + pending1.approvalId() + "/reject")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"Too late\"}"))
                .andExpect(status().isConflict());

        // 5. Timeout sweeper transitions expired PENDING -> TIMED_OUT
        ToolInvocationResult pending2 = proxy.invoke(new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m4-finance-bot", "user-2", ClearanceLevel.STANDARD,
                "wire_transfer", Map.of("amount", 1000, "account", "AC-200"), Instant.now()));
        ApprovalRequest r2 = approvalService.getByApprovalId(pending2.approvalId());
        r2.setExpiresAt(Instant.now().minusSeconds(10));
        approvalRepository.save(r2);
        approvalService.sweepExpiredApprovals();
        assertThat(approvalService.getByApprovalId(pending2.approvalId()).getStatus()).isEqualTo(ApprovalStatus.TIMED_OUT);

        // 6. Kill switch cascade cancels PENDING -> CANCELLED_BY_KILLSWITCH
        ToolInvocationResult pending3 = proxy.invoke(new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m4-finance-bot", "user-3", ClearanceLevel.STANDARD,
                "wire_transfer", Map.of("amount", 2000, "account", "AC-300"), Instant.now()));
        var ks = killSwitchService.activate(KillSwitchScope.TOOL, "wire_transfer", "Freeze wire", "admin");
        Thread.sleep(200);
        assertThat(approvalService.getByApprovalId(pending3.approvalId()).getStatus())
                .isEqualTo(ApprovalStatus.CANCELLED_BY_KILLSWITCH);
        killSwitchService.deactivate(ks.getId());
    }
}
