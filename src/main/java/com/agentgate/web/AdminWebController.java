package com.agentgate.web;

import com.agentgate.domain.approval.ApprovalService;
import com.agentgate.domain.approval.ApprovalStatus;
import com.agentgate.domain.audit.AuditExportService;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.AuditRecord;
import com.agentgate.domain.audit.HashChainVerifier;
import com.agentgate.domain.audit.LimitBreachAlertService;
import com.agentgate.domain.killswitch.KillSwitchScope;
import com.agentgate.domain.killswitch.KillSwitchService;
import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OpenApiImporterService;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.policy.PolicyPlaygroundService;
import com.agentgate.security.AgentService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Server-rendered Thymeleaf + HTMX Admin Console controller (FR4, FR7, FR8, FR9).
 */
@Controller
public class AdminWebController {

    private final ApprovalService approvalService;
    private final ToolRegistryService toolRegistryService;
    private final OpenApiImporterService openApiImporterService;
    private final PolicyManagementService policyManagementService;
    private final PolicyPlaygroundService playgroundService;
    private final KillSwitchService killSwitchService;
    private final AuditExportService auditExportService;
    private final HashChainVerifier hashChainVerifier;
    private final LimitBreachAlertService breachAlertService;
    private final AgentService agentService;
    private final ObjectMapper objectMapper;

    public AdminWebController(
            ApprovalService approvalService,
            ToolRegistryService toolRegistryService,
            OpenApiImporterService openApiImporterService,
            PolicyManagementService policyManagementService,
            PolicyPlaygroundService playgroundService,
            KillSwitchService killSwitchService,
            AuditExportService auditExportService,
            HashChainVerifier hashChainVerifier,
            LimitBreachAlertService breachAlertService,
            AgentService agentService,
            ObjectMapper objectMapper
    ) {
        this.approvalService = approvalService;
        this.toolRegistryService = toolRegistryService;
        this.openApiImporterService = openApiImporterService;
        this.policyManagementService = policyManagementService;
        this.playgroundService = playgroundService;
        this.killSwitchService = killSwitchService;
        this.auditExportService = auditExportService;
        this.hashChainVerifier = hashChainVerifier;
        this.breachAlertService = breachAlertService;
        this.agentService = agentService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/admin";
    }

    @GetMapping("/admin")
    public String dashboard(Model model) {
        model.addAttribute("activeNav", "dashboard");
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("agents", agentService.findAll());
        model.addAttribute("pendingApprovals", approvalService.listPending());
        model.addAttribute("activeKillSwitches", killSwitchService.findActive());
        model.addAttribute("policies", policyManagementService.listAllRules());
        model.addAttribute("recentAudits", auditExportService.search(null, null, null, null, null, null).stream().limit(8).toList());
        model.addAttribute("breachAlerts", breachAlertService.recentAlerts());
        model.addAttribute("breachAlertCount", breachAlertService.totalCount());
        model.addAttribute("chainStatus", hashChainVerifier.verify());
        return "admin/dashboard";
    }

    // --- Approvals ---

    @GetMapping("/admin/approvals")
    public String approvalsPage(Model model) {
        model.addAttribute("activeNav", "approvals");
        model.addAttribute("approvals", approvalService.listAll());
        model.addAttribute("pendingCount", approvalService.listPending().size());
        return "admin/approvals";
    }

    @PostMapping("/admin/approvals/{approvalId}/approve")
    public String approveHtmx(@PathVariable String approvalId, Authentication auth, Model model) {
        try {
            approvalService.approve(approvalId, actor(auth), "Approved via Admin Console");
            model.addAttribute("flashSuccess", "Approved and executed request " + approvalId);
        } catch (Exception ex) {
            model.addAttribute("flashError", ex.getMessage());
        }
        model.addAttribute("approvals", approvalService.listAll());
        return "admin/approvals :: approvalList";
    }

    @PostMapping("/admin/approvals/{approvalId}/reject")
    public String rejectHtmx(
            @PathVariable String approvalId,
            @RequestParam(required = false) String comment,
            Authentication auth,
            Model model
    ) {
        try {
            approvalService.reject(approvalId, actor(auth), comment != null && !comment.isBlank() ? comment : "Rejected via Admin Console");
            model.addAttribute("flashSuccess", "Rejected request " + approvalId);
        } catch (Exception ex) {
            model.addAttribute("flashError", ex.getMessage());
        }
        model.addAttribute("approvals", approvalService.listAll());
        return "admin/approvals :: approvalList";
    }

    @PostMapping("/admin/approvals/{approvalId}/edit")
    public String editAndApproveHtmx(
            @PathVariable String approvalId,
            @RequestParam String editedArgsJson,
            @RequestParam(required = false) String comment,
            Authentication auth,
            Model model
    ) {
        try {
            Map<String, Object> parsedArgs = objectMapper.readValue(editedArgsJson, new TypeReference<>() {});
            approvalService.editAndApprove(approvalId, actor(auth), parsedArgs,
                    comment != null && !comment.isBlank() ? comment : "Edited and approved via Admin Console");
            model.addAttribute("flashSuccess", "Edited arguments validated and executed for " + approvalId);
        } catch (Exception ex) {
            model.addAttribute("flashError", "Edit failed: " + ex.getMessage());
        }
        model.addAttribute("approvals", approvalService.listAll());
        return "admin/approvals :: approvalList";
    }

    // --- Tools & OpenAPI Importer ---

    @GetMapping("/admin/tools")
    public String toolsPage(Model model) {
        model.addAttribute("activeNav", "tools");
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("riskLevels", RiskLevel.values());
        model.addAttribute("toolTypes", ToolType.values());
        model.addAttribute("operationTypes", OperationType.values());
        return "admin/tools";
    }

    @PostMapping("/admin/tools/register")
    public String registerTool(
            @RequestParam String name,
            @RequestParam String description,
            @RequestParam ToolType toolType,
            @RequestParam RiskLevel riskLevel,
            @RequestParam OperationType operationType,
            @RequestParam String owningTeam,
            @RequestParam String endpointUrl,
            @RequestParam(defaultValue = "POST") String httpMethod,
            @RequestParam String inputSchemaJson,
            Model model
    ) {
        try {
            RegisteredTool tool = new RegisteredTool();
            tool.setName(name.trim());
            tool.setDescription(description);
            tool.setToolType(toolType);
            tool.setRiskLevel(riskLevel);
            tool.setOperationType(operationType);
            tool.setOwningTeam(owningTeam);
            tool.setEndpointUrl(endpointUrl);
            tool.setHttpMethod(httpMethod);
            tool.setInputSchemaJson(inputSchemaJson);
            tool.setEnabled(true);
            toolRegistryService.registerOrUpdate(tool);
            model.addAttribute("flashSuccess", "Registered tool '" + name + "'");
        } catch (Exception ex) {
            model.addAttribute("flashError", ex.getMessage());
        }
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("riskLevels", RiskLevel.values());
        return "admin/tools :: toolTable";
    }

    @PostMapping("/admin/tools/import-openapi")
    public String importOpenApi(
            @RequestParam String specContent,
            @RequestParam(required = false) String baseUrlOverride,
            @RequestParam(defaultValue = "MEDIUM") RiskLevel defaultRiskLevel,
            @RequestParam(defaultValue = "imported") String owningTeam,
            Model model
    ) {
        try {
            List<RegisteredTool> imported = openApiImporterService.importSpec(
                    specContent, baseUrlOverride, defaultRiskLevel, owningTeam);
            model.addAttribute("flashSuccess", "Imported " + imported.size() + " REST tool(s) from OpenAPI spec");
        } catch (Exception ex) {
            model.addAttribute("flashError", "OpenAPI import error: " + ex.getMessage());
        }
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("riskLevels", RiskLevel.values());
        return "admin/tools :: toolTable";
    }

    @PostMapping("/admin/tools/{name}/risk")
    public String updateToolRisk(@PathVariable String name, @RequestParam RiskLevel riskLevel, Model model) {
        toolRegistryService.updateRiskLevel(name, riskLevel);
        model.addAttribute("flashSuccess", "Updated risk level for " + name + " -> " + riskLevel);
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("riskLevels", RiskLevel.values());
        return "admin/tools :: toolTable";
    }

    @PostMapping("/admin/tools/{name}/toggle")
    public String toggleTool(@PathVariable String name, @RequestParam boolean enabled, Model model) {
        toolRegistryService.setEnabled(name, enabled);
        model.addAttribute("tools", toolRegistryService.findAll());
        model.addAttribute("riskLevels", RiskLevel.values());
        return "admin/tools :: toolTable";
    }

    // --- Policies & Playground ---

    @GetMapping("/admin/policies")
    public String policiesPage(Model model) {
        model.addAttribute("activeNav", "policies");
        model.addAttribute("policies", policyManagementService.listAllRules());
        model.addAttribute("currentVersion", policyManagementService.currentVersionNumber());
        model.addAttribute("effects", PolicyEffect.values());
        model.addAttribute("modes", PolicyMode.values());
        return "admin/policies";
    }

    @PostMapping("/admin/policies/create")
    public String createPolicy(
            @RequestParam String ruleId,
            @RequestParam(defaultValue = "100") int priority,
            @RequestParam PolicyEffect effect,
            @RequestParam PolicyMode mode,
            @RequestParam String agentId,
            @RequestParam String toolName,
            @RequestParam(defaultValue = "[]") String conditionsJson,
            @RequestParam(required = false) String description,
            Authentication auth,
            Model model
    ) {
        try {
            List<PolicyCondition> conditions = (conditionsJson == null || conditionsJson.isBlank())
                    ? Collections.emptyList()
                    : objectMapper.readValue(conditionsJson, new TypeReference<>() {});
            policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                    ruleId.trim(), priority, effect, mode, agentId.trim(), toolName.trim(), conditions, description, true
            ), actor(auth));
            model.addAttribute("flashSuccess", "Saved policy rule '" + ruleId + "' (hot-reloaded)");
        } catch (Exception ex) {
            model.addAttribute("flashError", "Policy error: " + ex.getMessage());
        }
        model.addAttribute("policies", policyManagementService.listAllRules());
        return "admin/policies :: policyTable";
    }

    @PostMapping("/admin/policies/{ruleId}/deactivate")
    public String deactivatePolicy(@PathVariable String ruleId, Authentication auth, Model model) {
        policyManagementService.deactivateRule(ruleId, actor(auth));
        model.addAttribute("flashSuccess", "Deactivated policy rule '" + ruleId + "'");
        model.addAttribute("policies", policyManagementService.listAllRules());
        return "admin/policies :: policyTable";
    }

    @PostMapping("/admin/playground/evaluate")
    public String evaluatePlayground(
            @RequestParam String agentId,
            @RequestParam(required = false) String endUserId,
            @RequestParam String toolName,
            @RequestParam(defaultValue = "{}") String argumentsJson,
            @RequestParam(required = false) String draftPolicyYamlOrJson,
            Model model
    ) {
        try {
            Map<String, Object> args = objectMapper.readValue(
                    argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson,
                    new TypeReference<>() {});
            PolicyPlaygroundService.PlaygroundResponse result = playgroundService.simulate(
                    new PolicyPlaygroundService.PlaygroundRequest(
                            agentId, endUserId, toolName, args, draftPolicyYamlOrJson));
            model.addAttribute("playgroundResult", result);
        } catch (Exception ex) {
            model.addAttribute("playgroundError", ex.getMessage());
        }
        return "admin/policies :: playgroundResultPanel";
    }

    // --- Kill Switch ---

    @GetMapping("/admin/killswitch")
    public String killSwitchPage(Model model) {
        model.addAttribute("activeNav", "killswitch");
        model.addAttribute("activeKills", killSwitchService.findActive());
        model.addAttribute("scopes", KillSwitchScope.values());
        return "admin/killswitch";
    }

    @PostMapping("/admin/killswitch/activate")
    public String activateKillSwitch(
            @RequestParam KillSwitchScope scope,
            @RequestParam(required = false) String targetValue,
            @RequestParam(required = false) String reason,
            Authentication auth,
            Model model
    ) {
        try {
            killSwitchService.activate(scope, targetValue, reason, actor(auth));
            model.addAttribute("flashSuccess", "Activated kill switch (" + scope + ")");
        } catch (Exception ex) {
            model.addAttribute("flashError", ex.getMessage());
        }
        model.addAttribute("activeKills", killSwitchService.findActive());
        return "admin/killswitch :: killSwitchList";
    }

    @PostMapping("/admin/killswitch/{id}/deactivate")
    public String deactivateKillSwitch(@PathVariable Long id, Model model) {
        killSwitchService.deactivate(id);
        model.addAttribute("flashSuccess", "Deactivated kill switch #" + id);
        model.addAttribute("activeKills", killSwitchService.findActive());
        return "admin/killswitch :: killSwitchList";
    }

    // --- Audit Log ---

    @GetMapping("/admin/audit")
    public String auditPage(Model model) {
        model.addAttribute("activeNav", "audit");
        model.addAttribute("records", auditExportService.search(null, null, null, null, null, null));
        model.addAttribute("outcomes", AuditOutcome.values());
        return "admin/audit";
    }

    @GetMapping("/admin/audit/table")
    public String filterAuditTable(
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String endUserId,
            @RequestParam(required = false) String toolName,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            Model model
    ) {
        AuditOutcome parsedOutcome = (outcome != null && !outcome.isBlank()) ? AuditOutcome.valueOf(outcome) : null;
        Instant fromInstant = parseOptionalInstant(from);
        Instant toInstant = parseOptionalInstant(to);
        List<AuditRecord> records = auditExportService.search(agentId, endUserId, toolName, parsedOutcome, fromInstant, toInstant);
        model.addAttribute("records", records);
        return "admin/audit :: auditTable";
    }

    private Instant parseOptionalInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (Exception ignored) {
            return LocalDateTime.parse(raw.trim()).toInstant(ZoneOffset.UTC);
        }
    }

    @PostMapping("/admin/audit/verify")
    public String verifyAuditHtmx(Model model) {
        model.addAttribute("verification", hashChainVerifier.verify());
        return "admin/audit :: verificationBanner";
    }

    private String actor(Authentication auth) {
        return auth != null ? auth.getName() : "admin";
    }
}
