package com.agentgate.web;

import com.agentgate.domain.audit.AuditExportService;
import com.agentgate.domain.audit.AuditOutcome;
import com.agentgate.domain.audit.AuditRecord;
import com.agentgate.domain.audit.HashChainVerifier;
import com.agentgate.domain.audit.LimitBreachAlert;
import com.agentgate.domain.audit.LimitBreachAlertService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AuditAdminController {

    private final AuditExportService auditExportService;
    private final HashChainVerifier hashChainVerifier;
    private final LimitBreachAlertService alertService;

    public AuditAdminController(
            AuditExportService auditExportService,
            HashChainVerifier hashChainVerifier,
            LimitBreachAlertService alertService
    ) {
        this.auditExportService = auditExportService;
        this.hashChainVerifier = hashChainVerifier;
        this.alertService = alertService;
    }

    @GetMapping("/alerts")
    public List<LimitBreachAlert> recentAlerts() {
        return alertService.recentAlerts();
    }

    @GetMapping("/audit")
    public List<AuditRecord> search(
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String endUserId,
            @RequestParam(required = false) String toolName,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        return auditExportService.search(agentId, endUserId, toolName, outcome, from, to);
    }

    @GetMapping("/audit/export")
    public ResponseEntity<String> export(
            @RequestParam(defaultValue = "json") String format,
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String endUserId,
            @RequestParam(required = false) String toolName,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        List<AuditRecord> records = auditExportService.search(agentId, endUserId, toolName, outcome, from, to);
        if ("csv".equalsIgnoreCase(format)) {
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"agentgate-audit.csv\"")
                    .contentType(MediaType.parseMediaType("text/csv"))
                    .body(auditExportService.exportCsv(records));
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"agentgate-audit.json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(auditExportService.exportJson(records));
    }

    @PostMapping("/audit/verify")
    public ResponseEntity<HashChainVerifier.VerificationResult> verifyChain() {
        return ResponseEntity.ok(hashChainVerifier.verify());
    }
}
