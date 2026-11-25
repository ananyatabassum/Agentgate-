package com.agentgate.domain.killswitch;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface KillSwitchRuleRepository extends JpaRepository<KillSwitchRule, Long> {

    List<KillSwitchRule> findAllByActiveTrueOrderByActivatedAtDesc();

    Optional<KillSwitchRule> findFirstByScopeAndTargetValueAndActiveTrue(KillSwitchScope scope, String targetValue);

    boolean existsByScopeAndTargetValueAndActiveTrue(KillSwitchScope scope, String targetValue);
}
