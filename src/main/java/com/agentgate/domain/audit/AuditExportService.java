package com.agentgate.domain.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class AuditExportService {

    private final AuditRecordRepository repository;
    private final ObjectMapper objectMapper;

    public AuditExportService(AuditRecordRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public List<AuditRecord> search(
            String agentId,
            String endUserId,
            String toolName,
            AuditOutcome outcome,
            Instant from,
            Instant to
    ) {
        Specification<AuditRecord> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (agentId != null && !agentId.isBlank()) {
                predicates.add(cb.equal(root.get("agentId"), agentId));
            }
            if (endUserId != null && !endUserId.isBlank()) {
                predicates.add(cb.equal(root.get("endUserId"), endUserId));
            }
            if (toolName != null && !toolName.isBlank()) {
                predicates.add(cb.equal(root.get("toolName"), toolName));
            }
            if (outcome != null) {
                predicates.add(cb.equal(root.get("outcome"), outcome));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("timestamp"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("timestamp"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return repository.findAll(spec, Sort.by(Sort.Direction.DESC, "sequenceNumber"));
    }

    public String exportCsv(List<AuditRecord> records) {
        StringBuilder sb = new StringBuilder();
        sb.append("id,sequenceNumber,traceId,timestamp,agentId,endUserId,toolName,decidingRuleId,policyVersion,policyMode,approvalStatus,outcome,latencyMs,prevHash,recordHash\n");
        for (AuditRecord r : records) {
            sb.append(r.getId()).append(',')
                    .append(r.getSequenceNumber()).append(',')
                    .append(csvEscape(r.getTraceId())).append(',')
                    .append(r.getTimestamp()).append(',')
                    .append(csvEscape(r.getAgentId())).append(',')
                    .append(csvEscape(r.getEndUserId())).append(',')
                    .append(csvEscape(r.getToolName())).append(',')
                    .append(csvEscape(r.getDecidingRuleId())).append(',')
                    .append(r.getPolicyVersion()).append(',')
                    .append(r.getPolicyMode()).append(',')
                    .append(csvEscape(r.getApprovalStatus())).append(',')
                    .append(r.getOutcome()).append(',')
                    .append(r.getLatencyMs()).append(',')
                    .append(r.getPrevHash()).append(',')
                    .append(r.getRecordHash()).append('\n');
        }
        return sb.toString();
    }

    public String exportJson(List<AuditRecord> records) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(records);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to export audit records to JSON", ex);
        }
    }

    private String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
