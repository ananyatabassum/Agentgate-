package com.agentgate;

import com.agentgate.config.AgentGateProperties;
import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.killswitch.KillSwitchService;
import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.LimitBreachAlertService;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.guard.BlastRadiusGuard;
import com.agentgate.gateway.guard.PayloadTruncationGuard;
import com.agentgate.gateway.guard.RateLimitAndQuotaGuard;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentService;
import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Milestone3PolicyAndGuardsTest {

    private static HttpServer mockServer;
    private static int mockPort;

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
    private KillSwitchService killSwitchService;

    @Autowired
    private RateLimitAndQuotaGuard rateLimitGuard;

    @Autowired
    private BlastRadiusGuard blastRadiusGuard;

    @Autowired
    private LimitBreachAlertService breachAlertService;

    @BeforeAll
    static void startMockDownstream() throws IOException {
        mockServer = HttpServer.create(new InetSocketAddress(0), 0);
        mockPort = mockServer.getAddress().getPort();

        mockServer.createContext("/refund", exchange -> {
            String resp = "{\"refunded\":true,\"contact\":\"customer@example.com\",\"phone\":\"+8801712345678\",\"nid\":\"1995123456789\"}";
            byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockServer.createContext("/big-payload", exchange -> {
            String big = "{\"data\":\"" + "A".repeat(20000) + "\"}";
            byte[] bytes = big.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockServer.start();
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @BeforeEach
    void setupFixtures() {
        rateLimitGuard.resetCounters();
        blastRadiusGuard.resetWindows();

        agentService.registerOrUpdate("m3-restricted-bot", "Restricted Bot", "sec1",
                ClearanceLevel.RESTRICTED, 100, 1000, 20, true);
        agentService.registerOrUpdate("m3-rate-bot", "Rate Bot", "sec2",
                ClearanceLevel.STANDARD, 2, 100, 2, true);

        RegisteredTool refundTool = new RegisteredTool();
        refundTool.setName("issue_refund");
        refundTool.setDescription("Issue BDT refund");
        refundTool.setToolType(ToolType.REST);
        refundTool.setRiskLevel(RiskLevel.MEDIUM);
        refundTool.setOperationType(OperationType.WRITE);
        refundTool.setOwningTeam("payments");
        refundTool.setHttpMethod("POST");
        refundTool.setEndpointUrl("http://localhost:" + mockPort + "/refund");
        refundTool.setInputSchemaJson("""
                {
                  "type": "object",
                  "properties": {
                    "amount": { "type": "number", "minimum": 1 },
                    "customerId": { "type": "string" }
                  },
                  "required": ["amount", "customerId"],
                  "additionalProperties": false
                }
                """);
        toolRegistryService.registerOrUpdate(refundTool);

        RegisteredTool bigTool = new RegisteredTool();
        bigTool.setName("export_report");
        bigTool.setDescription("Large response tool");
        bigTool.setToolType(ToolType.REST);
        bigTool.setRiskLevel(RiskLevel.LOW);
        bigTool.setOperationType(OperationType.READ);
        bigTool.setOwningTeam("analytics");
        bigTool.setHttpMethod("GET");
        bigTool.setEndpointUrl("http://localhost:" + mockPort + "/big-payload");
        bigTool.setInputSchemaJson("{\"type\":\"object\",\"properties\":{}}");
        toolRegistryService.registerOrUpdate(bigTool);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M3-REFUND-LIMIT", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m3-restricted-bot", "issue_refund",
                List.of(
                        new PolicyCondition("amount", ConditionOperator.LTE, 2000),
                        new PolicyCondition("customerId", ConditionOperator.EQUALS_END_USER, "$endUser.id")
                ),
                "Allow refund <= 2000 BDT for own customer", true), "test");
    }

    @Test
    void enforcesPoliciesSchemaRedactionTruncationRateLimitsKillSwitchAndPlayground() throws Exception {
        // 1. Legitimate call within 2000 BDT & matching endUser -> ALLOWED + PII redacted (RESTRICTED)
        ToolCallCommand validCmd = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "issue_refund", Map.of("amount", 1500, "customerId", "cust-1"), Instant.now());
        ToolInvocationResult ok = proxy.invoke(validCmd);
        assertThat(ok.success()).isTrue();
        String okJson = objectMapper.writeValueAsString(ok.data());
        assertThat(okJson).contains("[REDACTED_EMAIL]").contains("[REDACTED_BD_PHONE]").contains("[REDACTED_NID]");
        assertThat(okJson).doesNotContain("customer@example.com").doesNotContain("01712345678");

        // 2. Prompt-injected > 2000 BDT -> DEFAULT_DENY
        ToolCallCommand overLimit = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "issue_refund", Map.of("amount", 5000, "customerId", "cust-1"), Instant.now());
        ToolInvocationResult deniedOverLimit = proxy.invoke(overLimit);
        assertThat(deniedOverLimit.success()).isFalse();
        assertThat(deniedOverLimit.outcome()).isEqualTo(AuditOutcome.DENIED);

        // 3. Cross-customer IDOR attempt -> DENIED
        ToolCallCommand crossCustomer = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "issue_refund", Map.of("amount", 500, "customerId", "cust-999"), Instant.now());
        assertThat(proxy.invoke(crossCustomer).outcome()).isEqualTo(AuditOutcome.DENIED);

        // 4. Schema smuggling / bad type -> VALIDATION_FAILED
        ToolCallCommand badSchema = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "issue_refund", Map.of("amount", "five-hundred", "customerId", "cust-1", "extra", "hack"), Instant.now());
        assertThat(proxy.invoke(badSchema).outcome()).isEqualTo(AuditOutcome.VALIDATION_FAILED);

        // 5. Payload truncation (>16 KB)
        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M3-EXPORT", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m3-restricted-bot", "export_report", List.of(), "Allow export", true), "test");
        ToolCallCommand bigCmd = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "export_report", Map.of(), Instant.now());
        ToolInvocationResult bigRes = proxy.invoke(bigCmd);
        assertThat(bigRes.success()).isTrue();
        assertThat(String.valueOf(bigRes.data())).contains(PayloadTruncationGuard.TRUNCATION_NOTICE.trim());

        // 6. Rate limit enforcement (rateLimitPerMinute=2 for m3-rate-bot)
        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M3-RATE-ALLOW", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m3-rate-bot", "export_report", List.of(), "Allow rate bot", true), "test");
        for (int i = 0; i < 2; i++) {
            assertThat(proxy.invoke(new ToolCallCommand(
                    UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                    "m3-rate-bot", null, ClearanceLevel.STANDARD,
                    "export_report", Map.of(), Instant.now())).success()).isTrue();
        }
        ToolInvocationResult rateLimited = proxy.invoke(new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-rate-bot", null, ClearanceLevel.STANDARD,
                "export_report", Map.of(), Instant.now()));
        assertThat(rateLimited.outcome()).isEqualTo(AuditOutcome.RATE_LIMITED);
        assertThat(breachAlertService.recentAlerts())
                .anyMatch(a -> "m3-rate-bot".equals(a.getAgentId()) && "RATE_LIMIT_PER_MINUTE".equals(a.getLimitType()));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/alerts")
                        .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isOk());

        // 7. DRY_RUN mode allows execution while flagging WOULD_BLOCK
        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M3-DRYRUN-DENY", 200, PolicyEffect.DENY, PolicyMode.DRY_RUN,
                "m3-restricted-bot", "export_report", List.of(), "Dry run block", true), "test");
        ToolCallCommand dryCmd = new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "export_report", Map.of(), Instant.now());
        ToolInvocationResult dryRes = proxy.invoke(dryCmd);
        assertThat(dryRes.success()).isTrue();
        assertThat(dryCmd.isDryRunWouldBlock()).isTrue();

        // 8. Kill switch ALL_WRITE blocks issue_refund immediately
        var ks = killSwitchService.activate(KillSwitchScope.ALL_WRITE, "ALL_WRITE", "Incident", "admin");
        ToolInvocationResult killedRes = proxy.invoke(new ToolCallCommand(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "m3-restricted-bot", "cust-1", ClearanceLevel.RESTRICTED,
                "issue_refund", Map.of("amount", 100, "customerId", "cust-1"), Instant.now()));
        assertThat(killedRes.outcome()).isEqualTo(AuditOutcome.KILL_SWITCHED);
        killSwitchService.deactivate(ks.getId());

        // 9. Policy Playground dry-run evaluation via Admin REST API
        String adminBasic = Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8));
        String draftYaml = """
                ruleId: DRAFT-REFUND-CHECK
                effect: REQUIRE_APPROVAL
                mode: ENFORCED
                agentId: m3-restricted-bot
                toolName: issue_refund
                conditions:
                  - field: amount
                    operator: GT
                    value: 2000
                """;
        MvcResult pgRes = mockMvc.perform(post("/api/admin/playground/evaluate")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "agentId", "m3-restricted-bot",
                                "endUserId", "cust-1",
                                "toolName", "issue_refund",
                                "arguments", Map.of("amount", 3500, "customerId", "cust-1"),
                                "draftPolicyYamlOrJson", draftYaml
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode pgJson = objectMapper.readTree(pgRes.getResponse().getContentAsString());
        assertThat(pgJson.get("decision").asText()).isEqualTo("REQUIRE_APPROVAL");
        assertThat(pgJson.get("matchedRuleId").asText()).isEqualTo("DRAFT-REFUND-CHECK");
        assertThat(pgJson.get("guardTrace").isArray()).isTrue();
    }
}
