package com.agentgate;

import com.agentgate.domain.audit.AuditExportService;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.AuditRecord;
import com.agentgate.domain.audit.AuditRecordRepository;
import com.agentgate.domain.audit.AuditTrailService;
import com.agentgate.domain.audit.HashChainVerifier;
import com.agentgate.domain.policy.PolicyMode;
import com.agentgate.events.ToolCallCompletedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA3 Auditability Verification:
 * - Search query locates any call by agent/user/tool in < 1 second.
 * - Direct SQL UPDATE on any stored audit_records row is detected by HashChainVerifier with exact row ID.
 */
@SpringBootTest
@ActiveProfiles("test")
class AuditTamperVerificationTest {

    @Autowired
    private AuditTrailService auditTrailService;

    @Autowired
    private AuditExportService auditExportService;

    @Autowired
    private AuditRecordRepository auditRepository;

    @Autowired
    private HashChainVerifier verifier;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void fastAuditSearchAndExactTamperRowDetection() {
        String targetAgent = "qa3-agent-" + UUID.randomUUID().toString().substring(0, 6);
        String targetUser = "qa3-user-42";
        String targetTool = "qa3_lookup";

        for (int i = 0; i < 20; i++) {
            auditTrailService.recordEvent(new ToolCallCompletedEvent(
                    this,
                    UUID.randomUUID().toString(),
                    Instant.now().truncatedTo(ChronoUnit.MILLIS),
                    i == 12 ? targetAgent : "qa3-other-agent",
                    i == 12 ? targetUser : "qa3-other-user",
                    i == 12 ? targetTool : "qa3_other_tool",
                    Map.of("idx", i),
                    "RULE-QA3",
                    1,
                    PolicyMode.ENFORCED,
                    null,
                    null,
                    null,
                    AuditOutcome.ALLOWED,
                    4L,
                    "ok"
            ));
        }

        long searchStart = System.nanoTime();
        List<AuditRecord> found = auditExportService.search(
                targetAgent, targetUser, targetTool, AuditOutcome.ALLOWED, null, null);
        long searchMs = (System.nanoTime() - searchStart) / 1_000_000;

        assertThat(found).hasSize(1);
        assertThat(searchMs).isLessThan(1000L);

        assertThat(verifier.verify().valid()).isTrue();

        AuditRecord victim = found.get(0);
        Long victimId = victim.getId();
        String origExplanation = victim.getExplanation();
        long origLatency = victim.getLatencyMs();
        jdbcTemplate.update("UPDATE audit_records SET explanation = 'tampered', latency_ms = 999 WHERE id = ?", victimId);
        try {
            HashChainVerifier.VerificationResult result = verifier.verify();
            assertThat(result.valid()).isFalse();
            assertThat(result.tamperedRecordId()).isEqualTo(victimId);
        } finally {
            jdbcTemplate.update("UPDATE audit_records SET explanation = ?, latency_ms = ? WHERE id = ?",
                    origExplanation, origLatency, victimId);
        }
    }
}
