package com.agentgate;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.resilience.ToolResilienceDecorator;
import com.agentgate.security.AgentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Milestone2GatewayTest {

    private static HttpServer mockDownstreamServer;
    private static int downstreamPort;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AgentService agentService;

    @Autowired
    private ToolRegistryService toolRegistryService;

    @Autowired
    private ToolResilienceDecorator resilienceDecorator;

    @Autowired
    private PolicyManagementService policyManagementService;

    @BeforeAll
    static void startMockDownstream() throws IOException {
        mockDownstreamServer = HttpServer.create(new InetSocketAddress(0), 0);
        downstreamPort = mockDownstreamServer.getAddress().getPort();

        mockDownstreamServer.createContext("/orders/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String orderId = path.substring(path.lastIndexOf('/') + 1);
            String body = "{\"orderId\":\"" + orderId + "\",\"status\":\"DELIVERED\",\"total\":1500}";
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockDownstreamServer.createContext("/downstream-mcp", exchange -> {
            String body = "{\"jsonrpc\":\"2.0\",\"id\":\"1\",\"result\":{\"inventory\":42}}";
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockDownstreamServer.createContext("/flaky", exchange -> {
            byte[] bytes = "Downstream 500".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        mockDownstreamServer.start();
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockDownstreamServer != null) {
            mockDownstreamServer.stop(0);
        }
    }

    @Test
    void oauth2OpenApiImportMcpCallAndCircuitBreakerVisibility() throws Exception {
        agentService.registerOrUpdate("m2-bot", "M2 Bot", "m2-secret",
                ClearanceLevel.STANDARD, 60, 1000, 20, true);

        // 1. Mint OAuth2 access token via client_credentials
        String basicAuth = Base64.getEncoder().encodeToString("m2-bot:m2-secret".getBytes(StandardCharsets.UTF_8));
        MvcResult tokenRes = mockMvc.perform(post("/oauth2/token")
                        .header("Authorization", "Basic " + basicAuth)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("grant_type=client_credentials&scope=mcp:tools"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode tokenJson = objectMapper.readTree(tokenRes.getResponse().getContentAsString());
        String accessToken = tokenJson.get("access_token").asText();
        assertThat(accessToken).isNotBlank();

        // 2. Import OpenAPI spec via Admin API
        String openApiYaml = """
                openapi: 3.0.1
                info:
                  title: Orders API
                  version: "1.0"
                servers:
                  - url: http://localhost:%d
                paths:
                  /orders/{orderId}:
                    get:
                      operationId: get_order
                      summary: Fetch an order by ID
                      parameters:
                        - name: orderId
                          in: path
                          required: true
                          schema:
                            type: string
                      responses:
                        "200":
                          description: OK
                """.formatted(downstreamPort);

        String adminBasic = Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(post("/api/admin/tools/import-openapi")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "specContent", openApiYaml,
                                "defaultRiskLevel", "LOW",
                                "owningTeam", "orders"
                        ))))
                .andExpect(status().isOk());

        // Also register an MCP downstream tool
        RegisteredTool mcpTool = new RegisteredTool();
        mcpTool.setName("check_inventory");
        mcpTool.setDescription("Check warehouse inventory");
        mcpTool.setToolType(ToolType.MCP);
        mcpTool.setRiskLevel(RiskLevel.LOW);
        mcpTool.setOperationType(OperationType.READ);
        mcpTool.setOwningTeam("warehouse");
        mcpTool.setEndpointUrl("http://localhost:" + downstreamPort + "/downstream-mcp");
        mcpTool.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"sku\":{\"type\":\"string\"}}}");
        toolRegistryService.registerOrUpdate(mcpTool);

        // Allow m2-bot to invoke get_order and check_inventory under default-deny policy engine
        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M2-ALLOW-ORDER", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m2-bot", "get_order", java.util.List.of(), "Allow M2 get_order", true), "test");
        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M2-ALLOW-INV", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m2-bot", "check_inventory", java.util.List.of(), "Allow M2 check_inventory", true), "test");

        // 3. Call MCP tools/list and verify both tools appear
        String listBody = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
        MvcResult listRes = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listBody))
                .andExpect(status().isOk())
                .andReturn();
        String listJson = listRes.getResponse().getContentAsString();
        assertThat(listJson).contains("get_order").contains("check_inventory");

        // 4. Invoke REST tool via MCP tools/call
        String callRest = """
                {
                  "jsonrpc": "2.0",
                  "id": 2,
                  "method": "tools/call",
                  "params": {
                    "name": "get_order",
                    "arguments": { "orderId": "ORD-99" }
                  }
                }
                """;
        MvcResult callRestRes = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .header("X-End-User-Id", "cust-101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(callRest))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(callRestRes.getResponse().getContentAsString()).contains("ORD-99").contains("DELIVERED");

        // 5. Invoke MCP downstream tool via MCP tools/call
        String callMcp = """
                {
                  "jsonrpc": "2.0",
                  "id": 3,
                  "method": "tools/call",
                  "params": {
                    "name": "check_inventory",
                    "arguments": { "sku": "SKU-1" }
                  }
                }
                """;
        MvcResult callMcpRes = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(callMcp))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(callMcpRes.getResponse().getContentAsString()).contains("42");

        // 6. Force circuit breaker OPEN -> verify tool dynamically hidden from tools/list (FR10)
        resilienceDecorator.getCircuitBreaker("get_order").transitionToForcedOpenState();
        MvcResult listAfterTrip = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listBody))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterTrip.getResponse().getContentAsString()).doesNotContain("get_order");
        assertThat(listAfterTrip.getResponse().getContentAsString()).contains("check_inventory");

        resilienceDecorator.getCircuitBreaker("get_order").transitionToClosedState();

        // 6b. Real consecutive HTTP 500 failures trip CircuitBreaker automatically -> tool hidden from tools/list
        RegisteredTool flakyTool = new RegisteredTool();
        flakyTool.setName("flaky_service");
        flakyTool.setDescription("Flaky downstream service");
        flakyTool.setToolType(ToolType.REST);
        flakyTool.setRiskLevel(RiskLevel.LOW);
        flakyTool.setOperationType(OperationType.READ);
        flakyTool.setOwningTeam("ops");
        flakyTool.setHttpMethod("GET");
        flakyTool.setEndpointUrl("http://localhost:" + downstreamPort + "/flaky");
        flakyTool.setInputSchemaJson("{\"type\":\"object\",\"properties\":{}}");
        toolRegistryService.registerOrUpdate(flakyTool);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-M2-ALLOW-FLAKY", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "m2-bot", "flaky_service", java.util.List.of(), "Allow M2 flaky_service", true), "test");

        String callFlaky = "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"flaky_service\",\"arguments\":{}}}";
        for (int i = 0; i < 6; i++) {
            mockMvc.perform(post("/mcp/message")
                            .header("Authorization", "Bearer " + accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(callFlaky))
                    .andExpect(status().isOk());
        }
        assertThat(resilienceDecorator.getCircuitBreaker("flaky_service").getState().name()).isEqualTo("OPEN");
        MvcResult listAfterAutoTrip = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listBody))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterAutoTrip.getResponse().getContentAsString()).doesNotContain("flaky_service");

        // 7. Disable agent -> existing token immediately rejected (403)
        agentService.setEnabled("m2-bot", false);
        mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listBody))
                .andExpect(status().isForbidden());
    }
}
