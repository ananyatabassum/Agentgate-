package com.agentgate.domain.agent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AgentProfileRepository extends JpaRepository<AgentProfile, Long> {

    Optional<AgentProfile> findByAgentId(String agentId);

    boolean existsByAgentId(String agentId);
}
