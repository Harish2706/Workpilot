package com.labslot.workflow;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowRepository extends JpaRepository<Workflow, Long> {

    List<Workflow> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

    Optional<Workflow> findByIdAndWorkspaceId(Long id, UUID workspaceId);
}
