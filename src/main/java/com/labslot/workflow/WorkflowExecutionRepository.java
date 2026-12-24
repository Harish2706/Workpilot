package com.labslot.workflow;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowExecutionRepository extends JpaRepository<WorkflowExecution, Long> {

    Optional<WorkflowExecution> findFirstByWorkflowIdOrderByCreatedAtDesc(Long workflowId);

    Optional<WorkflowExecution> findByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    List<WorkflowExecution> findByWorkflowId(Long workflowId);
}
