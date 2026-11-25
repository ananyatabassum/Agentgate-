package com.agentgate.gateway.policy;

import com.agentgate.domain.policy.ConditionOperator;
import com.agentgate.domain.policy.PolicyCondition;
import com.agentgate.gateway.command.ToolCallCommand;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Built-in PolicyConditionEvaluator strategy beans supporting numeric thresholds (BDT),
 * end-user ownership matching, collection membership, and regex predicates.
 */
@Configuration
public class StandardPolicyConditionEvaluators {

    @Bean
    public PolicyConditionEvaluator eqEvaluator() {
        return new AbstractConditionEvaluator(ConditionOperator.EQ) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                if (actual instanceof Number && expected instanceof Number) {
                    return toBigDecimal(actual).compareTo(toBigDecimal(expected)) == 0;
                }
                return Objects.equals(String.valueOf(actual), String.valueOf(expected));
            }
        };
    }

    @Bean
    public PolicyConditionEvaluator neqEvaluator() {
        return new AbstractConditionEvaluator(ConditionOperator.NEQ) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                if (actual instanceof Number && expected instanceof Number) {
                    return toBigDecimal(actual).compareTo(toBigDecimal(expected)) != 0;
                }
                return !Objects.equals(String.valueOf(actual), String.valueOf(expected));
            }
        };
    }

    @Bean
    public PolicyConditionEvaluator ltEvaluator() {
        return numericComparator(ConditionOperator.LT, cmp -> cmp < 0);
    }

    @Bean
    public PolicyConditionEvaluator lteEvaluator() {
        return numericComparator(ConditionOperator.LTE, cmp -> cmp <= 0);
    }

    @Bean
    public PolicyConditionEvaluator gtEvaluator() {
        return numericComparator(ConditionOperator.GT, cmp -> cmp > 0);
    }

    @Bean
    public PolicyConditionEvaluator gteEvaluator() {
        return numericComparator(ConditionOperator.GTE, cmp -> cmp >= 0);
    }

    @Bean
    public PolicyConditionEvaluator inEvaluator() {
        return new AbstractConditionEvaluator(ConditionOperator.IN) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                if (expected instanceof Collection<?> col) {
                    return col.stream().anyMatch(item -> Objects.equals(String.valueOf(actual), String.valueOf(item)));
                }
                return false;
            }
        };
    }

    @Bean
    public PolicyConditionEvaluator regexEvaluator() {
        return new AbstractConditionEvaluator(ConditionOperator.REGEX) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                if (actual == null || expected == null) {
                    return false;
                }
                return Pattern.compile(String.valueOf(expected)).matcher(String.valueOf(actual)).matches();
            }
        };
    }

    @Bean
    public PolicyConditionEvaluator equalsEndUserEvaluator() {
        return new AbstractConditionEvaluator(ConditionOperator.EQUALS_END_USER) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                if (actual == null || cmd.getEndUserId() == null || cmd.getEndUserId().isBlank()) {
                    return false;
                }
                return Objects.equals(String.valueOf(actual), cmd.getEndUserId());
            }
        };
    }

    private PolicyConditionEvaluator numericComparator(
            ConditionOperator op,
            java.util.function.IntPredicate predicate
    ) {
        return new AbstractConditionEvaluator(op) {
            @Override
            protected boolean evaluateValue(Object actual, Object expected, ToolCallCommand cmd) {
                BigDecimal actualNum = toBigDecimal(actual);
                BigDecimal expectedNum = toBigDecimal(expected);
                if (actualNum == null || expectedNum == null) {
                    return false;
                }
                return predicate.test(actualNum.compareTo(expectedNum));
            }
        };
    }

    private abstract static class AbstractConditionEvaluator implements PolicyConditionEvaluator {
        private final ConditionOperator operator;

        protected AbstractConditionEvaluator(ConditionOperator operator) {
            this.operator = operator;
        }

        @Override
        public ConditionOperator operator() {
            return operator;
        }

        @Override
        public boolean matches(PolicyCondition condition, ToolCallCommand command) {
            Object actual = extractField(command.getEffectiveArgs(), condition.field());
            if (actual == null) {
                return false;
            }
            return evaluateValue(actual, condition.value(), command);
        }

        protected abstract boolean evaluateValue(Object actual, Object expected, ToolCallCommand command);

        protected Object extractField(Map<String, Object> args, String fieldPath) {
            if (args == null || fieldPath == null || fieldPath.isBlank()) {
                return null;
            }
            String[] parts = fieldPath.split("\\.");
            Object current = args;
            for (String part : parts) {
                if (current instanceof Map<?, ?> map) {
                    current = map.get(part);
                } else {
                    return null;
                }
            }
            return current;
        }

        protected BigDecimal toBigDecimal(Object val) {
            if (val == null) {
                return null;
            }
            try {
                return new BigDecimal(String.valueOf(val));
            } catch (NumberFormatException ex) {
                return null;
            }
        }
    }
}
