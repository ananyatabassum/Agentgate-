package com.agentgate.domain.tool;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RegisteredToolRepository extends JpaRepository<RegisteredTool, Long> {

    Optional<RegisteredTool> findByName(String name);

    List<RegisteredTool> findAllByEnabledTrueOrderByNameAsc();

    boolean existsByName(String name);
}
