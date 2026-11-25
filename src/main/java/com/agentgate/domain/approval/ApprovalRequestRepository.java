package com.agentgate.domain.approval;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {

    Optional<ApprovalRequest> findByApprovalId(String approvalId);

    List<ApprovalRequest> findAllByStatusOrderByCreatedAtDesc(ApprovalStatus status);

    List<ApprovalRequest> findAllByStatusAndExpiresAtBefore(ApprovalStatus status, Instant cutoff);

    List<ApprovalRequest> findAllByStatusAndAgentId(ApprovalStatus status, String agentId);

    List<ApprovalRequest> findAllByStatusAndToolName(ApprovalStatus status, String toolName);

    List<ApprovalRequest> findAllByStatusAndToolNameIn(ApprovalStatus status, List<String> toolNames);

    List<ApprovalRequest> findAllByOrderByCreatedAtDesc();
}
