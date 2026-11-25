package com.agentgate.domain.tool;

import com.agentgate.events.ToolRegistryChangedEvent;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Service
public class ToolRegistryService {

    private final RegisteredToolRepository toolRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Cache<String, Optional<RegisteredTool>> toolCache = Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(Duration.ofSeconds(10))
            .build();

    public ToolRegistryService(RegisteredToolRepository toolRepository, ApplicationEventPublisher eventPublisher) {
        this.toolRepository = toolRepository;
        this.eventPublisher = eventPublisher;
    }

    public List<RegisteredTool> findAll() {
        return toolRepository.findAll();
    }

    public List<RegisteredTool> findAllEnabled() {
        return toolRepository.findAllByEnabledTrueOrderByNameAsc();
    }

    public Optional<RegisteredTool> findByName(String name) {
        return toolCache.get(name, toolRepository::findByName);
    }

    @Transactional
    public RegisteredTool registerOrUpdate(RegisteredTool tool) {
        RegisteredTool target = toolRepository.findByName(tool.getName()).orElseGet(RegisteredTool::new);
        target.setName(tool.getName());
        target.setDescription(tool.getDescription() != null ? tool.getDescription() : tool.getName());
        target.setToolType(tool.getToolType() != null ? tool.getToolType() : ToolType.REST);
        target.setRiskLevel(tool.getRiskLevel() != null ? tool.getRiskLevel() : RiskLevel.MEDIUM);
        target.setOperationType(tool.getOperationType() != null ? tool.getOperationType() : OperationType.READ);
        target.setOwningTeam(tool.getOwningTeam() != null ? tool.getOwningTeam() : "platform");
        target.setInputSchemaJson(tool.getInputSchemaJson() != null && !tool.getInputSchemaJson().isBlank()
                ? tool.getInputSchemaJson()
                : "{\"type\":\"object\",\"properties\":{}}");
        target.setEndpointUrl(tool.getEndpointUrl());
        target.setHttpMethod(tool.getHttpMethod());
        target.setDownstreamServerId(tool.getDownstreamServerId());
        target.setDownstreamToolName(tool.getDownstreamToolName());
        target.setHeadersJson(tool.getHeadersJson());
        target.setEnabled(tool.isEnabled());

        RegisteredTool saved = toolRepository.save(target);
        toolCache.invalidate(saved.getName());
        eventPublisher.publishEvent(new ToolRegistryChangedEvent(this, saved.getName()));
        return saved;
    }

    @Transactional
    public RegisteredTool setEnabled(String toolName, boolean enabled) {
        RegisteredTool tool = toolRepository.findByName(toolName)
                .orElseThrow(() -> new IllegalArgumentException("Tool not found: " + toolName));
        tool.setEnabled(enabled);
        RegisteredTool saved = toolRepository.save(tool);
        toolCache.invalidate(saved.getName());
        eventPublisher.publishEvent(new ToolRegistryChangedEvent(this, saved.getName()));
        return saved;
    }

    @Transactional
    public RegisteredTool updateRiskLevel(String toolName, RiskLevel riskLevel) {
        RegisteredTool tool = toolRepository.findByName(toolName)
                .orElseThrow(() -> new IllegalArgumentException("Tool not found: " + toolName));
        tool.setRiskLevel(riskLevel);
        RegisteredTool saved = toolRepository.save(tool);
        toolCache.invalidate(saved.getName());
        eventPublisher.publishEvent(new ToolRegistryChangedEvent(this, saved.getName()));
        return saved;
    }
}
