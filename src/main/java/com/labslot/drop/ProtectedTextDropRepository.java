package com.labslot.drop;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProtectedTextDropRepository extends JpaRepository<ProtectedTextDrop, Long> {

    Optional<ProtectedTextDrop> findByCodeHash(String codeHash);

    boolean existsByCodeHash(String codeHash);

    @Query("""
            SELECT d FROM ProtectedTextDrop d
            WHERE d.expiresAt <= :cutoff
               OR (d.maxReads IS NOT NULL AND d.readCount >= d.maxReads)
            """)
    List<ProtectedTextDrop> findExpiredOrBurned(@Param("cutoff") Instant cutoff);

    @Query("""
            SELECT COALESCE(SUM(d.sizeBytes), 0) FROM ProtectedTextDrop d
            WHERE d.expiresAt > :now
              AND (d.maxReads IS NULL OR d.readCount < d.maxReads)
            """)
    long sumActiveBytes(@Param("now") Instant now);
}
