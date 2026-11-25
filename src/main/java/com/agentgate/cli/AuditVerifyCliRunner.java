package com.agentgate.cli;

import com.agentgate.domain.audit.HashChainVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * CLI verification runner triggered when `--verify-audit` is passed on startup (FR7).
 */
@Component
public class AuditVerifyCliRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditVerifyCliRunner.class);

    private final HashChainVerifier verifier;
    private final ConfigurableApplicationContext context;

    public AuditVerifyCliRunner(HashChainVerifier verifier, ConfigurableApplicationContext context) {
        this.verifier = verifier;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("verify-audit")) {
            return;
        }
        HashChainVerifier.VerificationResult result = verifier.verify();
        if (result.valid()) {
            log.info("[AUDIT VERIFY OK] {}", result.message());
            System.out.println("AUDIT_VERIFY_OK: " + result.message());
            System.exit(SpringApplication.exit(context, () -> 0));
        } else {
            log.error("[AUDIT VERIFY FAILED] {}", result.message());
            System.err.println("AUDIT_VERIFY_FAILED: " + result.message());
            System.exit(SpringApplication.exit(context, () -> 1));
        }
    }
}
