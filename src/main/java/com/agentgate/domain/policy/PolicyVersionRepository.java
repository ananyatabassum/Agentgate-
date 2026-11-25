package com.agentgate.domain.policy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PolicyVersionRepository extends JpaRepository<PolicyVersion, Long> {

    Optional<PolicyVersion> findTopByActiveTrueOrderByVersionNumberDesc();

    Optional<PolicyVersion> findTopByOrderByVersionNumberDesc();
}
