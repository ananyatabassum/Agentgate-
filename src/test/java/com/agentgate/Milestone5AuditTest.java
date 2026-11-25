package com.agentgate;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.AuditRecord;
import com.agentgate.domain.audit.AuditRecordRepository;
import com.agentgate.domain.audit.HashChainVerifier;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Milestone5AuditTest {

    private static HttpServer mockServer;
    private static int mockPort;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GovernedToolProxy proxy;

    @Autowired
    private AgentService agentService;

    @Autowired
    private ToolRegistryService toolRegistryService;

    @Autowired
    private PolicyManagementService policyManagementService;

    @Autowired
    private AuditRecordRepository auditRepository;

    @Autowired
    private HashChainVerifier verifier;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void startMock() throws IOException {
        mockServer = HttpServer.create(new InetSocketAddress(0), 0);
        mockPort = mockServer.getAddress().getPort();
        mockServer.createContext("/ping", exchange -> {
            byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockServer.start();
    }

    @AfterAll
    static void stopMock() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @Test
    void concurrencySafeHashChainExportSearchAndTamperDetection() throws Exception {
        agentService.registerOrUpdate("m5-audit-bot", "Audit Bot", "sec5",
                ClearanceLevel.STANDARD, 500, 5000, 100, true);

        RegisteredTool ping = new RegisteredTool();
        ping.setName("audit_ping");
        ping.setDescription("Audit ping");
        ping.setToolType(ToolType.REST);
        ping.setRiskLevel(RiskLevel.LOW);
        ping.setOperationType(OperationType.READ);
        ping.setOwningTeam("ops");
        ping.setHttpMethod("GET");
        ping.setEndpointUrl("http://localhost:" + mockPort + "/ping");
        ping.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"note\":{\"type\":\"string\"}}}");
        toolRegistryService.registerOrUpdate(ping);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M5-PING", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m5-audit-bot", "audit_ping", List.of(), "Allow ping", true), "test");

        // Run 40 concurrent virtual-thread calls (mix of allowed and denied)
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    String tool = (idx % 5 == 0) ? "unknown_tool" : "audit_ping";
                    proxy.invoke(new ToolCallCommand(
                            UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                            "m5-audit-bot", "user-" + (idx % 3), ClearanceLevel.STANDARD,
                            tool, Map.of("note", "call-" + idx, "b_key", 1, "a_key", 2), Instant.now()));
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        }

        // Verify hash chain is intact across all records
        HashChainVerifier.VerificationResult clean = verifier.verify();
        assertThat(clean.valid()).isTrue();
        assertThat(clean.totalRecords()).isGreaterThanOrEqualTo(40);

        String adminBasic = Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8));

        // Search & CSV export
        MvcResult csvRes = mockMvc.perform(get("/api/admin/audit/export")
                        .param("format", "csv")
                        .param("agentId", "m5-audit-bot")
                        .param("outcome", AuditOutcome.ALLOWED.name())
                        .header("Authorization", "Basic " + adminBasic))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(csvRes.getResponse().getContentAsString()).contains("audit_ping").contains("sequenceNumber");

        // Verify endpoint returns valid=true before tampering
        MvcResult verifyOk = mockMvc.perform(post("/api/admin/audit/verify")
                        .header("Authorization", "Basic " + adminBasic))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(verifyOk.getResponse().getContentAsString()).contains("\"valid\":true");

        // Direct SQL UPDATE tampering on a stored row -> verifier detects exact tampered row ID
        List<AuditRecord> all = auditRepository.findAllByOrderBySequenceNumberAsc();
        AuditRecord victim = all.get(all.size() / 2);
        String originalToolName = victim.getToolName();
        jdbcTemplate.update("UPDATE audit_records SET tool_name = 'tampered_tool' WHERE id = ?", victim.getId());
        try {
            HashChainVerifier.VerificationResult tampered = verifier.verify();
            assertThat(tampered.valid()).isFalse();
            assertThat(tampered.tamperedRecordId()).isEqualTo(victim.getId());
        } finally {
            jdbcTemplate.update("UPDATE audit_records SET tool_name = ? WHERE id = ?", originalToolName, victim.getId());
        }
    }
}
