package com.agentgate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Milestone6AdminUiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void loginPageRenders() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("AgentGate")));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminConsoleViewsAndHtmxEndpointsRenderCleanly() throws Exception {
        mockMvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Governance Control Plane")))
                .andExpect(content().string(containsString("Breach Alerts")));

        mockMvc.perform(get("/admin/approvals"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Human Approval Queue")));

        mockMvc.perform(get("/admin/tools"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tool Registry")));

        mockMvc.perform(get("/admin/policies"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Policy Playground")));

        mockMvc.perform(get("/admin/killswitch"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Emergency Kill Switch")));

        mockMvc.perform(get("/admin/audit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tamper-Evident Audit Explorer")))
                .andExpect(content().string(containsString("name=\"from\"")));

        mockMvc.perform(get("/admin/audit/table")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2030-01-01T00:00:00Z"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/admin/audit/verify").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Audit chain verified")));

        mockMvc.perform(post("/admin/playground/evaluate")
                        .with(csrf())
                        .param("agentId", "ui-bot")
                        .param("endUserId", "cust-1")
                        .param("toolName", "unknown_tool")
                        .param("argumentsJson", "{\"amount\":100}"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Simulated Decision")));
    }
}
