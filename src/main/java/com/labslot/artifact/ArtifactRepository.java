package com.labslot.artifact;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ArtifactRepository extends JpaRepository<Artifact, Long> {

    Optional<Artifact> findByIdAndWorkspaceId(Long id, UUID workspaceId);

    List<Artifact> findByExecutionIdOrderByIdAsc(Long executionId);

    List<Artifact> findByExpiresAtBefore(Instant cutoff);
}
