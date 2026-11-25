package com.agentgate.gateway.adapter;

import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adapter executing registered REST/OpenAPI tools via Java 21 virtual-thread-friendly RestClient.
 */
@Component
public class RestOpenApiAdapter implements DownstreamToolAdapter {

    private static final Logger log = LoggerFactory.getLogger(RestOpenApiAdapter.class);
    private static final Pattern PATH_PARAM_PATTERN = Pattern.compile("\\{([^}]+)}");

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public RestOpenApiAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public boolean supports(ToolType toolType) {
        return toolType == ToolType.REST;
    }

    @Override
    public ToolInvocationResult invoke(RegisteredTool tool, ToolCallCommand command) {
        long start = System.currentTimeMillis();
        String rawUrl = tool.getEndpointUrl();
        if (rawUrl == null || rawUrl.isBlank()) {
            return ToolInvocationResult.blocked(AuditOutcome.DOWNSTREAM_ERROR,
                    "REST tool " + tool.getName() + " has no endpointUrl configured",
                    command.getTraceId(), System.currentTimeMillis() - start);
        }

        Map<String, Object> remainingArgs = new LinkedHashMap<>(command.getEffectiveArgs());
        String resolvedUrl = substitutePathParams(rawUrl, remainingArgs);

        HttpMethod method = HttpMethod.valueOf(
                tool.getHttpMethod() != null && !tool.getHttpMethod().isBlank()
                        ? tool.getHttpMethod().toUpperCase()
                        : "POST");

        if (method == HttpMethod.GET || method == HttpMethod.DELETE) {
            UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(resolvedUrl);
            remainingArgs.forEach((k, v) -> {
                if (v != null) {
                    uriBuilder.queryParam(k, v);
                }
            });
            resolvedUrl = uriBuilder.toUriString();
        }

        RestClient.RequestBodySpec requestSpec = restClient.method(method).uri(resolvedUrl);
        applyCustomHeaders(tool, requestSpec);
        if (command.getTraceId() != null) {
            requestSpec.header("X-Trace-Id", command.getTraceId());
        }

        if (method != HttpMethod.GET && method != HttpMethod.DELETE) {
            requestSpec.contentType(MediaType.APPLICATION_JSON).body(remainingArgs);
        }

        try {
            String responseBody = requestSpec.retrieve().body(String.class);
            Object parsed = parseResponse(responseBody);
            long latency = System.currentTimeMillis() - start;
            return ToolInvocationResult.success(parsed, command.getTraceId(), latency);
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            log.warn("REST downstream error traceId={} tool={} err={}", command.getTraceId(), tool.getName(), ex.getMessage());
            throw new DownstreamInvocationException("REST downstream call failed for " + tool.getName() + ": " + ex.getMessage(), ex);
        }
    }

    private String substitutePathParams(String template, Map<String, Object> args) {
        Matcher matcher = PATH_PARAM_PATTERN.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            Object val = args.remove(key);
            String replacement = val != null ? Matcher.quoteReplacement(String.valueOf(val)) : "";
            matcher.appendReplacement(sb, replacement);
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private void applyCustomHeaders(RegisteredTool tool, RestClient.RequestBodySpec spec) {
        if (tool.getHeadersJson() == null || tool.getHeadersJson().isBlank()) {
            return;
        }
        try {
            Map<String, String> headers = objectMapper.readValue(tool.getHeadersJson(), new TypeReference<>() {});
            headers.forEach(spec::header);
        } catch (Exception ex) {
            log.warn("Failed to parse custom headers for tool {}: {}", tool.getName(), ex.getMessage());
        }
    }

    private Object parseResponse(String body) {
        if (body == null || body.isBlank()) {
            return Map.of("status", "ok");
        }
        try {
            return objectMapper.readValue(body, Object.class);
        } catch (Exception ignored) {
            return body;
        }
    }
}
