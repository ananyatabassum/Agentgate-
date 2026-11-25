package com.agentgate.domain.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Walks the entire audit_records table in sequence order and flags the exact tampered row ID (FR7, QA3).
 */
@Service
public class HashChainVerifier {

    public record VerificationResult(
            boolean valid,
            long totalRecords,
            Long tamperedRecordId,
            Long tamperedSequenceNumber,
            String message
    ) {
    }

    private final AuditRecordRepository auditRecordRepository;

    public HashChainVerifier(AuditRecordRepository auditRecordRepository) {
        this.auditRecordRepository = auditRecordRepository;
    }

    @Transactional(readOnly = true)
    public VerificationResult verify() {
        List<AuditRecord> records = auditRecordRepository.findAllByOrderBySequenceNumberAsc();
        long expectedSeq = 1L;
        String expectedPrevHash = AuditHashUtil.GENESIS_HASH;

        for (AuditRecord record : records) {
            if (!Long.valueOf(expectedSeq).equals(record.getSequenceNumber())) {
                return new VerificationResult(false, records.size(), record.getId(), record.getSequenceNumber(),
                        "Sequence gap/mismatch at id=" + record.getId() + ": expected seq=" + expectedSeq
                                + ", found=" + record.getSequenceNumber());
            }
            if (!expectedPrevHash.equals(record.getPrevHash())) {
                return new VerificationResult(false, records.size(), record.getId(), record.getSequenceNumber(),
                        "Broken prevHash link at id=" + record.getId() + " (seq=" + record.getSequenceNumber() + ")");
            }
            String recomputed = AuditHashUtil.computeHash(record);
            if (!recomputed.equals(record.getRecordHash())) {
                return new VerificationResult(false, records.size(), record.getId(), record.getSequenceNumber(),
                        "SHA-256 hash mismatch (tampering detected) at id=" + record.getId()
                                + " (seq=" + record.getSequenceNumber() + ")");
            }
            expectedSeq++;
            expectedPrevHash = record.getRecordHash();
        }
        return new VerificationResult(true, records.size(), null, null,
                "Audit chain verified cleanly across " + records.size() + " record(s)");
    }
}
