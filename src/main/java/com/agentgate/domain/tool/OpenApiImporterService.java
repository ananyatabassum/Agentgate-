package com.agentgate.domain.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses OpenAPI 3.x JSON/YAML specs and auto-registers governed REST tools with zero Java code changes (FR1, QA5).
 */
@Service
public class OpenApiImporterService {

    private final ToolRegistryService toolRegistryService;
    private final ObjectMapper objectMapper;

    public OpenApiImporterService(ToolRegistryService toolRegistryService, ObjectMapper objectMapper) {
        this.toolRegistryService = toolRegistryService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<RegisteredTool> importSpec(
            String specContent,
            String baseUrlOverride,
            RiskLevel defaultRiskLevel,
            String owningTeam
    ) {
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        options.setResolveFully(true);

        SwaggerParseResult parseResult = new OpenAPIV3Parser().readContents(specContent, null, options);
        OpenAPI openAPI = parseResult.getOpenAPI();
        if (openAPI == null || openAPI.getPaths() == null) {
            String errs = parseResult.getMessages() != null ? String.join("; ", parseResult.getMessages()) : "Invalid OpenAPI spec";
            throw new IllegalArgumentException("Failed to parse OpenAPI specification: " + errs);
        }

        String baseUrl = resolveBaseUrl(openAPI, baseUrlOverride);
        RiskLevel fallbackRisk = defaultRiskLevel != null ? defaultRiskLevel : RiskLevel.MEDIUM;
        String team = (owningTeam != null && !owningTeam.isBlank()) ? owningTeam : "imported";

        List<RegisteredTool> imported = new ArrayList<>();
        openAPI.getPaths().forEach((path, pathItem) -> {
            if (pathItem == null) {
                return;
            }
            pathItem.readOperationsMap().forEach((httpMethod, operation) -> {
                RegisteredTool tool = buildToolFromOperation(path, httpMethod, operation, baseUrl, fallbackRisk, team);
                imported.add(toolRegistryService.registerOrUpdate(tool));
            });
        });
        return imported;
    }

    private String resolveBaseUrl(OpenAPI openAPI, String baseUrlOverride) {
        if (baseUrlOverride != null && !baseUrlOverride.isBlank()) {
            return stripTrailingSlash(baseUrlOverride.trim());
        }
        if (openAPI.getServers() != null && !openAPI.getServers().isEmpty() && openAPI.getServers().get(0).getUrl() != null) {
            return stripTrailingSlash(openAPI.getServers().get(0).getUrl().trim());
        }
        return "http://localhost:8080";
    }

    private String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private RegisteredTool buildToolFromOperation(
            String path,
            PathItem.HttpMethod httpMethod,
            Operation operation,
            String baseUrl,
            RiskLevel defaultRiskLevel,
            String owningTeam
    ) {
        String toolName = deriveToolName(path, httpMethod, operation);
        String description = operation.getSummary() != null
                ? operation.getSummary()
                : (operation.getDescription() != null ? operation.getDescription() : httpMethod.name() + " " + path);

        OperationType opType = (httpMethod == PathItem.HttpMethod.GET || httpMethod == PathItem.HttpMethod.HEAD)
                ? OperationType.READ
                : OperationType.WRITE;

        RiskLevel riskLevel = resolveRiskLevel(operation, defaultRiskLevel);

        RegisteredTool tool = new RegisteredTool();
        tool.setName(toolName);
        tool.setDescription(description);
        tool.setToolType(ToolType.REST);
        tool.setRiskLevel(riskLevel);
        tool.setOperationType(opType);
        tool.setOwningTeam(owningTeam);
        tool.setHttpMethod(httpMethod.name());
        tool.setEndpointUrl(baseUrl + path);
        tool.setInputSchemaJson(buildInputSchemaJson(operation));
        tool.setEnabled(true);
        return tool;
    }

    private String deriveToolName(String path, PathItem.HttpMethod method, Operation operation) {
        if (operation.getOperationId() != null && !operation.getOperationId().isBlank()) {
            return operation.getOperationId().trim().replaceAll("[^a-zA-Z0-9_-]", "_");
        }
        String sanitizedPath = path.replaceAll("[{}]", "").replaceAll("[^a-zA-Z0-9]+", "_");
        String name = (method.name().toLowerCase() + "_" + sanitizedPath).replaceAll("_+", "_");
        return name.endsWith("_") ? name.substring(0, name.length() - 1) : name;
    }

    private RiskLevel resolveRiskLevel(Operation operation, RiskLevel fallback) {
        if (operation.getExtensions() != null && operation.getExtensions().get("x-risk-level") != null) {
            try {
                return RiskLevel.valueOf(operation.getExtensions().get("x-risk-level").toString().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String buildInputSchemaJson(Operation operation) {
        Map<String, Object> properties = new LinkedHashMap<>();
        Set<String> required = new LinkedHashSet<>();

        if (operation.getParameters() != null) {
            for (Parameter param : operation.getParameters()) {
                if (param.getName() == null) {
                    continue;
                }
                properties.put(param.getName(), schemaToMap(param.getSchema(), param.getDescription()));
                if (Boolean.TRUE.equals(param.getRequired())) {
                    required.add(param.getName());
                }
            }
        }

        if (operation.getRequestBody() != null && operation.getRequestBody().getContent() != null) {
            MediaType jsonMedia = operation.getRequestBody().getContent().get("application/json");
            if (jsonMedia != null && jsonMedia.getSchema() != null) {
                Schema<?> bodySchema = jsonMedia.getSchema();
                if (bodySchema.getProperties() != null) {
                    bodySchema.getProperties().forEach((propName, propSchema) ->
                            properties.put(propName, schemaToMap(propSchema, propSchema.getDescription())));
                }
                if (bodySchema.getRequired() != null) {
                    required.addAll(bodySchema.getRequired());
                }
            }
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "object");
        root.put("properties", properties);
        if (!required.isEmpty()) {
            root.put("required", new ArrayList<>(required));
        }
        root.put("additionalProperties", false);
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception ex) {
            return "{\"type\":\"object\",\"properties\":{}}";
        }
    }

    private Map<String, Object> schemaToMap(Schema<?> schema, String description) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (schema == null) {
            map.put("type", "string");
            return map;
        }
        if (schema.getType() != null) {
            map.put("type", schema.getType());
        } else if (schema.getTypes() != null && !schema.getTypes().isEmpty()) {
            map.put("type", schema.getTypes().iterator().next());
        } else {
            map.put("type", "string");
        }
        if (description != null && !description.isBlank()) {
            map.put("description", description);
        } else if (schema.getDescription() != null) {
            map.put("description", schema.getDescription());
        }
        if (schema.getEnum() != null && !schema.getEnum().isEmpty()) {
            map.put("enum", schema.getEnum());
        }
        if (schema.getMinimum() != null) {
            map.put("minimum", schema.getMinimum());
        }
        if (schema.getMaximum() != null) {
            map.put("maximum", schema.getMaximum());
        }
        if (schema.getPattern() != null) {
            map.put("pattern", schema.getPattern());
        }
        if (schema.getItems() != null) {
            map.put("items", schemaToMap(schema.getItems(), null));
        }
        if (schema.getProperties() != null && !schema.getProperties().isEmpty()) {
            Map<String, Object> nestedProps = new LinkedHashMap<>();
            schema.getProperties().forEach((k, v) -> nestedProps.put(k, schemaToMap(v, v.getDescription())));
            map.put("properties", nestedProps);
        }
        return map;
    }
}
