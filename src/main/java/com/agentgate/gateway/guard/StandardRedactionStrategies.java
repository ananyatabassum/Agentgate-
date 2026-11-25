package com.agentgate.gateway.guard;

import com.agentgate.domain.agent.ClearanceLevel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.regex.Pattern;

/**
 * Built-in PII Redaction strategies for email addresses, Bangladeshi phone numbers, and Bangladeshi NIDs (FR5).
 */
@Configuration
public class StandardRedactionStrategies {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern BD_PHONE_PATTERN =
            Pattern.compile("(?:\\+?88)?01[3-9]\\d{8}");
    private static final Pattern BD_NID_PATTERN =
            Pattern.compile("\\b(?:\\d{10}|\\d{13}|\\d{17})\\b");

    @Bean
    public RedactionStrategy emailRedactionStrategy() {
        return new RegexRedactionStrategy(
                EMAIL_PATTERN,
                "[REDACTED_EMAIL]",
                level -> level == ClearanceLevel.RESTRICTED
        );
    }

    @Bean
    public RedactionStrategy bdPhoneRedactionStrategy() {
        return new RegexRedactionStrategy(
                BD_PHONE_PATTERN,
                "[REDACTED_BD_PHONE]",
                level -> level == ClearanceLevel.RESTRICTED || level == ClearanceLevel.STANDARD
        );
    }

    @Bean
    public RedactionStrategy bdNidRedactionStrategy() {
        return new RegexRedactionStrategy(
                BD_NID_PATTERN,
                "[REDACTED_NID]",
                level -> level == ClearanceLevel.RESTRICTED || level == ClearanceLevel.STANDARD
        );
    }

    private static final class RegexRedactionStrategy implements RedactionStrategy {
        private final Pattern pattern;
        private final String replacement;
        private final java.util.function.Predicate<ClearanceLevel> clearancePredicate;

        private RegexRedactionStrategy(
                Pattern pattern,
                String replacement,
                java.util.function.Predicate<ClearanceLevel> clearancePredicate
        ) {
            this.pattern = pattern;
            this.replacement = replacement;
            this.clearancePredicate = clearancePredicate;
        }

        @Override
        public boolean appliesTo(ClearanceLevel clearanceLevel) {
            return clearancePredicate.test(clearanceLevel);
        }

        @Override
        public String redact(String input) {
            return input == null ? null : pattern.matcher(input).replaceAll(replacement);
        }
    }
}
