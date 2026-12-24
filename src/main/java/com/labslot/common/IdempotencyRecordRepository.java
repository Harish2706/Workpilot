package com.labslot.common;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByWorkspaceIdAndScopeAndIdempotencyKey(
            UUID workspaceId,
            String scope,
            String idempotencyKey
    );

    List<IdempotencyRecord> findByExpiresAtBefore(Instant cutoff);
}
