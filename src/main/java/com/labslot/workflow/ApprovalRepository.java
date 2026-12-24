package com.labslot.workflow;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalRepository extends JpaRepository<Approval, Long> {

    Optional<Approval> findFirstByWorkflowIdOrderByCreatedAtDesc(Long workflowId);
}
