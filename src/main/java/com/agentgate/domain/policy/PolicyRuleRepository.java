package com.agentgate.domain.policy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PolicyRuleRepository extends JpaRepository<PolicyRule, Long> {

    List<PolicyRule> findAllByActiveTrueOrderByPriorityDescIdAsc();

    Optional<PolicyRule> findByRuleId(String ruleId);
}
