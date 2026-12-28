package com.labslot.analytics;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnalyticsSessionRepository extends JpaRepository<AnalyticsSession, String> {

    @Query("SELECT s.day, AVG(s.durationSeconds), COUNT(s) FROM AnalyticsSession s WHERE s.day >= :since GROUP BY s.day")
    List<Object[]> aggregateAvgDurationByDaySince(@Param("since") LocalDate since);

    @Query("SELECT AVG(s.durationSeconds) FROM AnalyticsSession s WHERE s.day >= :since")
    Double averageDurationSince(@Param("since") LocalDate since);

    @Query("SELECT s.stableVisitorHash FROM AnalyticsSession s GROUP BY s.stableVisitorHash HAVING COUNT(s) >= 2")
    List<String> findReturningVisitorHashesBySessions();

    @Query("SELECT COUNT(DISTINCT s.stableVisitorHash) FROM AnalyticsSession s WHERE s.day = :day AND s.stableVisitorHash IN ("
            + "SELECT s2.stableVisitorHash FROM AnalyticsSession s2 GROUP BY s2.stableVisitorHash HAVING COUNT(s2) >= 2)")
    long countReturningByDay(@Param("day") LocalDate day);
}
