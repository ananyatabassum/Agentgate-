package com.agentgate;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.domain.policy.PolicyEffect;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.domain.tool.OperationType;
import com.agentgate.domain.tool.RegisteredTool;
import com.agentgate.domain.tool.RiskLevel;
import com.agentgate.domain.tool.ToolRegistryService;
import com.agentgate.domain.tool.ToolType;
import com.agentgate.gateway.command.ToolCallCommand;
import com.agentgate.gateway.command.ToolInvocationResult;
import com.agentgate.gateway.policy.PolicyManagementService;
import com.agentgate.gateway.proxy.GovernedToolProxy;
import com.agentgate.security.AgentService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA2 Performance Benchmark:
 * 100+ calls/sec against mocked fast downstream tool -> p95 gateway overhead <= 30 ms.
 */
@SpringBootTest
@ActiveProfiles("test")
class GatewayOverheadBenchmarkTest {

    private static HttpServer fastDownstream;
    private static int fastPort;

    @Autowired
    private GovernedToolProxy proxy;

    @Autowired
    private AgentService agentService;

    @Autowired
    private ToolRegistryService toolRegistryService;

    @Autowired
    private PolicyManagementService policyManagementService;

    @BeforeAll
    static void startFastDownstream() throws IOException {
        fastDownstream = HttpServer.create(new InetSocketAddress(0), 0);
        fastPort = fastDownstream.getAddress().getPort();
        byte[] okBytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        fastDownstream.createContext("/fast", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, okBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(okBytes);
            }
        });
        fastDownstream.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        fastDownstream.start();
    }

    @AfterAll
    static void stopFastDownstream() {
        if (fastDownstream != null) {
            fastDownstream.stop(0);
        }
    }

    @Test
    void p95LatencyAt100RpsIsUnder30Ms() throws Exception {
        agentService.registerOrUpdate("qa2-bench-bot", "Bench Bot", "bench-sec",
                ClearanceLevel.STANDARD, 10000, 100000, 10000, true);

        RegisteredTool fastTool = new RegisteredTool();
        fastTool.setName("qa2_fast_read");
        fastTool.setDescription("Fast benchmark tool");
        fastTool.setToolType(ToolType.REST);
        fastTool.setRiskLevel(RiskLevel.LOW);
        fastTool.setOperationType(OperationType.READ);
        fastTool.setOwningTeam("perf");
        fastTool.setHttpMethod("GET");
        fastTool.setEndpointUrl("http://localhost:" + fastPort + "/fast");
        fastTool.setInputSchemaJson("{\"type\":\"object\",\"properties\":{\"seq\":{\"type\":\"integer\"}}}");
        toolRegistryService.registerOrUpdate(fastTool);

        policyManagementService.upsertRule(new PolicyManagementService.UpsertRuleCommand(
                "RULE-QA2-ALLOW", 100, PolicyEffect.ALLOW, PolicyMode.ENFORCED,
                "qa2-bench-bot", "qa2_fast_read", List.of(), "Allow benchmark tool", true), "qa2");

        // Warmup JVM, Caffeine caches, Jackson & HttpClient pool
        for (int i = 0; i < 40; i++) {
            ToolInvocationResult warmup = proxy.invoke(new ToolCallCommand(
                    UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                    "qa2-bench-bot", "u1", ClearanceLevel.STANDARD,
                    "qa2_fast_read", Map.of("seq", i), Instant.now()));
            assertThat(warmup.success()).isTrue();
        }

        // Execute 250 calls across 4 concurrent virtual-thread workers (sustains > 100 RPS without Windows timer-tick stalls)
        int totalCalls = 250;
        int workers = 4;
        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>(totalCalls));
        java.util.concurrent.atomic.AtomicInteger counter = new java.util.concurrent.atomic.AtomicInteger(0);
        long benchStart = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(workers);
            for (int w = 0; w < workers; w++) {
                futures.add(executor.submit(() -> {
                    while (true) {
                        int idx = counter.getAndIncrement();
                        if (idx >= totalCalls) {
                            break;
                        }
                        long t0 = System.nanoTime();
                        ToolInvocationResult res = proxy.invoke(new ToolCallCommand(
                                UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                                "qa2-bench-bot", "u1", ClearanceLevel.STANDARD,
                                "qa2_fast_read", Map.of("seq", idx), Instant.now()));
                        long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
                        assertThat(res.success()).isTrue();
                        latenciesMs.add(elapsedMs);
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        }
        long totalMs = Math.max(1, (System.nanoTime() - benchStart) / 1_000_000);
        double achievedRps = (totalCalls * 1000.0) / totalMs;

        Collections.sort(latenciesMs);
        int p95Index = (int) Math.ceil(totalCalls * 0.95) - 1;
        long p95Ms = latenciesMs.get(Math.min(p95Index, latenciesMs.size() - 1));

        System.out.printf("QA2 Benchmark: totalCalls=%d totalMs=%d rps=%.1f p95Ms=%d%n",
                totalCalls, totalMs, achievedRps, p95Ms);

        assertThat(achievedRps).isGreaterThanOrEqualTo(100.0);
        assertThat(p95Ms)
                .as("Gateway p95 latency at >= 100 RPS must be <= 30 ms (observed %d ms)", p95Ms)
                .isLessThanOrEqualTo(30L);
    }
}
