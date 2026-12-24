package com.labslot.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface StepMemoCacheRepository extends JpaRepository<StepMemoCache, Long> {

    Optional<StepMemoCache> findByWorkspaceIdAndCacheKey(UUID workspaceId, String cacheKey);

    List<StepMemoCache> findByExpiresAtBefore(Instant cutoff);
}
