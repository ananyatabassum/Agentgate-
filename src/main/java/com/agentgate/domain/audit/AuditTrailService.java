package com.agentgate.domain.audit;

import com.agentgate.domain.agent.ClearanceLevel;
import com.agentgate.events.ToolCallCompletedEvent;
import com.agentgate.gateway.guard.RedactionStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Concurrency-safe tamper-evident audit writer using ReentrantLock + REQUIRES_NEW transactions
 * and canonical sorted-key JSON serialization (FR7, Guardrails 3, 4, 6).
 */
@Service
public class AuditTrailService {

    private static final Logger log = LoggerFactory.getLogger(AuditTrailService.class);

    private final AuditRecordRepository auditRecordRepository;
    private final ObjectMapper canonicalObjectMapper;
    private final List<RedactionStrategy> redactionStrategies;
    private final TransactionTemplate requiresNewTx;
    private final ReentrantLock chainLock = new ReentrantLock();

    public AuditTrailService(
            AuditRecordRepository auditRecordRepository,
            @Qualifier("canonicalObjectMapper") ObjectMapper canonicalObjectMapper,
            List<RedactionStrategy> redactionStrategies,
            PlatformTransactionManager transactionManager
    ) {
        this.auditRecordRepository = auditRecordRepository;
        this.canonicalObjectMapper = canonicalObjectMapper;
        this.redactionStrategies = redactionStrategies;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onToolCallCompleted(ToolCallCompletedEvent event) {
        recordEvent(event);
    }

    public AuditRecord recordEvent(ToolCallCompletedEvent event) {
        String redactedArgsJson = serializeRedactedArgs(event.getArguments());
        Instant ts = (event.getEventTimestamp() != null ? event.getEventTimestamp() : Instant.now())
                .truncatedTo(ChronoUnit.MILLIS);

        chainLock.lock();
        try {
            return requiresNewTx.execute(status -> {
                var latestOpt = auditRecordRepository.findTopByOrderBySequenceNumberDesc();
                long nextSeq = latestOpt.map(r -> r.getSequenceNumber() + 1).orElse(1L);
                String prevHash = latestOpt.map(AuditRecord::getRecordHash).orElse(AuditHashUtil.GENESIS_HASH);

                AuditRecord record = new AuditRecord();
                record.setSequenceNumber(nextSeq);
                record.setPrevHash(prevHash);
                record.setTraceId(event.getTraceId());
                record.setTimestamp(ts);
                record.setAgentId(event.getAgentId());
                record.setEndUserId(event.getEndUserId());
                record.setToolName(event.getToolName());
                record.setRedactedArgsJson(redactedArgsJson);
                record.setDecidingRuleId(event.getDecidingRuleId());
                record.setPolicyVersion(event.getPolicyVersion());
                record.setPolicyMode(event.getPolicyMode());
                record.setApprovalId(event.getApprovalId());
                record.setApproverId(event.getApproverId());
                record.setApprovalStatus(event.getApprovalStatus());
                record.setOutcome(event.getOutcome());
                record.setLatencyMs(event.getLatencyMs());
                record.setExplanation(event.getExplanation());
                record.setRecordHash(AuditHashUtil.computeHash(record));

                return auditRecordRepository.saveAndFlush(record);
            });
        } catch (Exception ex) {
            log.error("Failed to persist audit record traceId={} tool={}: {}",
                    event.getTraceId(), event.getToolName(), ex.getMessage(), ex);
            throw ex;
        } finally {
            chainLock.unlock();
        }
    }

    private String serializeRedactedArgs(Map<String, Object> args) {
        if (args == null || args.isEmpty()) {
            return "{}";
        }
        try {
            Object redacted = redactValue(args);
            return canonicalObjectMapper.writeValueAsString(redacted);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Object redactValue(Object value) {
        if (value instanceof String str) {
            String current = str;
            for (RedactionStrategy strategy : redactionStrategies) {
                if (strategy.appliesTo(ClearanceLevel.RESTRICTED)) {
                    current = strategy.redact(current);
                }
            }
            return current;
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> copy.put(k, redactValue(v)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(redactValue(item));
            }
            return copy;
        }
        return value;
    }
}
