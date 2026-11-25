package com.agentgate;

import com.agentgate.domain.agent.ClearanceLevel;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA5 Adoption Proof:
 * Zero-code REST tool onboarding by importing an OpenAPI spec, setting risk level to MEDIUM,
 * adding an ALLOW policy, and invoking via unified MCP endpoint.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiOnboardingIntegrationTest {

    private static HttpServer externalRestApi;
    private static int restPort;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AgentService agentService;

    @BeforeAll
    static void startExternalApi() throws IOException {
        externalRestApi = HttpServer.create(new InetSocketAddress(0), 0);
        restPort = externalRestApi.getAddress().getPort();
        externalRestApi.createContext("/invoices/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String resp = "{\"credited\":true,\"path\":\"" + path + "\",\"body\":" + body + "}";
            byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        externalRestApi.start();
    }

    @AfterAll
    static void stopExternalApi() {
        if (externalRestApi != null) {
            externalRestApi.stop(0);
        }
    }

    @Test
    void zeroCodeOpenApiOnboardingEndToEnd() throws Exception {
        String adminBasic = Base64.getEncoder().encodeToString("admin:admin123".getBytes(StandardCharsets.UTF_8));

        // Step 1: Register agent
        agentService.registerOrUpdate("qa5-billing-bot", "Billing Bot", "qa5-secret",
                ClearanceLevel.STANDARD, 60, 1000, 20, true);

        // Step 2: Import OpenAPI 3.0 spec
        String openApiSpec = """
                openapi: 3.0.1
                info:
                  title: Billing Service
                  version: "1.0"
                servers:
                  - url: http://localhost:%d
                paths:
                  /invoices/{invoiceId}/credit:
                    post:
                      operationId: apply_invoice_credit
                      summary: Apply credit to an invoice
                      parameters:
                        - name: invoiceId
                          in: path
                          required: true
                          schema:
                            type: string
                      requestBody:
                        required: true
                        content:
                          application/json:
                            schema:
                              type: object
                              required: [amount]
                              properties:
                                amount:
                                  type: number
                                  minimum: 1
                """.formatted(restPort);

        mockMvc.perform(post("/api/admin/tools/import-openapi")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "specContent", openApiSpec,
                                "defaultRiskLevel", "LOW",
                                "owningTeam", "billing"
                        ))))
                .andExpect(status().isOk());

        // Step 3: Set risk level to MEDIUM and add ALLOW policy
        mockMvc.perform(post("/api/admin/tools/apply_invoice_credit/risk")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riskLevel\":\"MEDIUM\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/policies")
                        .header("Authorization", "Basic " + adminBasic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "ruleId", "RULE-QA5-CREDIT",
                                "priority", 100,
                                "effect", "ALLOW",
                                "mode", "ENFORCED",
                                "agentId", "qa5-billing-bot",
                                "toolName", "apply_invoice_credit",
                                "conditions", List.of(Map.of("field", "amount", "operator", "LTE", "value", 2000)),
                                "description", "Allow invoice credit <= 2000",
                                "active", true
                        ))))
                .andExpect(status().isOk());

        // Step 4: Obtain OAuth2 token & invoke tool via MCP
        String botBasic = Base64.getEncoder().encodeToString("qa5-billing-bot:qa5-secret".getBytes(StandardCharsets.UTF_8));
        MvcResult tokenRes = mockMvc.perform(post("/oauth2/token")
                        .header("Authorization", "Basic " + botBasic)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("grant_type=client_credentials&scope=mcp:tools"))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken = objectMapper.readTree(tokenRes.getResponse().getContentAsString()).get("access_token").asText();

        MvcResult mcpRes = mockMvc.perform(post("/mcp/message")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "jsonrpc": "2.0",
                                  "id": 99,
                                  "method": "tools/call",
                                  "params": {
                                    "name": "apply_invoice_credit",
                                    "arguments": { "invoiceId": "INV-77", "amount": 500 }
                                  }
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode rpc = objectMapper.readTree(mcpRes.getResponse().getContentAsString());
        assertThat(rpc.path("result").path("isError").asBoolean()).isFalse();
        assertThat(mcpRes.getResponse().getContentAsString()).contains("INV-77").contains("credited");
    }
}
