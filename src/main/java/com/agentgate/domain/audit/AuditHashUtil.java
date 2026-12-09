package com.agentgate.domain.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

/**
 * Canonical SHA-256 hash calculation for tamper-evident audit records.
 */
public final class AuditHashUtil {

    public static final String GENESIS_HASH = "GENESIS";

    private AuditHashUtil() {
    }

    public static String computeHash(AuditRecord record) {
        String canonicalPayload = String.join("|",
                String.valueOf(record.getSequenceNumber()),
                record.getPrevHash(),
                record.getTraceId(),
                record.getTimestamp().truncatedTo(ChronoUnit.MILLIS).toString(),
                record.getAgentId(),
                record.getEndUserId() != null ? record.getEndUserId() : "NONE",
                record.getToolName(),
                record.getRedactedArgsJson(),
                record.getDecidingRuleId() != null ? record.getDecidingRuleId() : "DEFAULT_DENY",
                String.valueOf(record.getPolicyVersion()),
                record.getPolicyMode().name(),
                record.getApprovalStatus() != null ? record.getApprovalStatus() : "NOT_REQUIRED",
                record.getOutcome().name(),
                String.valueOf(record.getLatencyMs())
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalPayload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
