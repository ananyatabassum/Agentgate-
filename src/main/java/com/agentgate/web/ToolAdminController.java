package com.agentgate.web;

import com.agentgate.domain.agent.AgentProfile;
import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.tool.OpenApiImporterService;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.security.AgentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class ToolAdminController {

    private final ToolRegistryService toolRegistryService;
    private final OpenApiImporterService openApiImporterService;
    private final AgentService agentService;

    public ToolAdminController(
            ToolRegistryService toolRegistryService,
            OpenApiImporterService openApiImporterService,
            AgentService agentService
    ) {
        this.toolRegistryService = toolRegistryService;
        this.openApiImporterService = openApiImporterService;
        this.agentService = agentService;
    }

    public record ToolRegistrationRequest(
            String name,
            String description,
            ToolType toolType,
            RiskLevel riskLevel,
            OperationType operationType,
            String owningTeam,
            String inputSchemaJson,
            String endpointUrl,
            String httpMethod,
            String downstreamServerId,
            String downstreamToolName,
            String headersJson,
            Boolean enabled
    ) {
    }

    public record OpenApiImportRequest(
            String specContent,
            String baseUrlOverride,
            RiskLevel defaultRiskLevel,
            String owningTeam
    ) {
    }

    public record AgentRegistrationRequest(
            String agentId,
            String displayName,
            String clientSecret,
            ClearanceLevel clearanceLevel,
            Integer rateLimitPerMinute,
            Integer dailyQuota,
            Integer writeBlastRadiusPerHour,
            Boolean enabled
    ) {
    }

    @GetMapping("/tools")
    public List<RegisteredTool> listTools() {
        return toolRegistryService.findAll();
    }

    @PostMapping("/tools")
    public ResponseEntity<RegisteredTool> registerTool(@RequestBody ToolRegistrationRequest request) {
        RegisteredTool tool = new RegisteredTool();
        tool.setName(request.name());
        tool.setDescription(request.description());
        tool.setToolType(request.toolType());
        tool.setRiskLevel(request.riskLevel());
        tool.setOperationType(request.operationType());
        tool.setOwningTeam(request.owningTeam());
        tool.setInputSchemaJson(request.inputSchemaJson());
        tool.setEndpointUrl(request.endpointUrl());
        tool.setHttpMethod(request.httpMethod());
        tool.setDownstreamServerId(request.downstreamServerId());
        tool.setDownstreamToolName(request.downstreamToolName());
        tool.setHeadersJson(request.headersJson());
        tool.setEnabled(request.enabled() == null || request.enabled());
        return ResponseEntity.ok(toolRegistryService.registerOrUpdate(tool));
    }

    @PostMapping("/tools/{name}/risk")
    public ResponseEntity<RegisteredTool> updateRisk(
            @PathVariable String name,
            @RequestBody Map<String, String> body
    ) {
        RiskLevel level = RiskLevel.valueOf(body.get("riskLevel").toUpperCase());
        return ResponseEntity.ok(toolRegistryService.updateRiskLevel(name, level));
    }

    @PostMapping("/tools/{name}/toggle")
    public ResponseEntity<RegisteredTool> toggleTool(
            @PathVariable String name,
            @RequestParam boolean enabled
    ) {
        return ResponseEntity.ok(toolRegistryService.setEnabled(name, enabled));
    }

    @PostMapping("/tools/import-openapi")
    public ResponseEntity<List<RegisteredTool>> importOpenApiJson(@RequestBody OpenApiImportRequest request) {
        List<RegisteredTool> tools = openApiImporterService.importSpec(
                request.specContent(),
                request.baseUrlOverride(),
                request.defaultRiskLevel(),
                request.owningTeam()
        );
        return ResponseEntity.ok(tools);
    }

    @PostMapping(value = "/tools/import-openapi/file", consumes = "multipart/form-data")
    public ResponseEntity<List<RegisteredTool>> importOpenApiFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "baseUrlOverride", required = false) String baseUrlOverride,
            @RequestParam(value = "defaultRiskLevel", required = false) RiskLevel defaultRiskLevel,
            @RequestParam(value = "owningTeam", required = false) String owningTeam
    ) throws Exception {
        String content = new String(file.getBytes(), StandardCharsets.UTF_8);
        List<RegisteredTool> tools = openApiImporterService.importSpec(
                content, baseUrlOverride, defaultRiskLevel, owningTeam);
        return ResponseEntity.ok(tools);
    }

    @GetMapping("/agents")
    public List<AgentProfile> listAgents() {
        return agentService.findAll();
    }

    @PostMapping("/agents")
    public ResponseEntity<AgentProfile> registerAgent(@RequestBody AgentRegistrationRequest request) {
        AgentProfile saved = agentService.registerOrUpdate(
                request.agentId(),
                request.displayName(),
                request.clientSecret(),
                request.clearanceLevel(),
                request.rateLimitPerMinute(),
                request.dailyQuota(),
                request.writeBlastRadiusPerHour(),
                request.enabled()
        );
        return ResponseEntity.ok(saved);
    }

    @PostMapping("/agents/{agentId}/toggle")
    public ResponseEntity<AgentProfile> toggleAgent(
            @PathVariable String agentId,
            @RequestParam boolean enabled
    ) {
        return ResponseEntity.ok(agentService.setEnabled(agentId, enabled));
    }
}
