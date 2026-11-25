package com.agentgate.domain.audit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LimitBreachAlertRepository extends JpaRepository<LimitBreachAlert, Long> {

    List<LimitBreachAlert> findTop20ByOrderByOccurredAtDesc();

    List<LimitBreachAlert> findAllByAgentIdOrderByOccurredAtDesc(String agentId);
}
