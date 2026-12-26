package com.labslot.analytics;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PageviewEventRepository extends JpaRepository<PageviewEvent, Long> {

    boolean existsByDayAndVisitorHash(LocalDate day, String visitorHash);

    @Query("SELECT COUNT(DISTINCT e.visitorHash) FROM PageviewEvent e WHERE e.day = :day")
    long countDistinctVisitorsByDay(@Param("day") LocalDate day);

    @Query("SELECT COUNT(DISTINCT e.visitorHash) FROM PageviewEvent e WHERE e.day >= :since")
    long countDistinctVisitorsSince(@Param("since") LocalDate since);

    @Query("SELECT e.day, COUNT(e), COUNT(DISTINCT e.visitorHash) FROM PageviewEvent e WHERE e.day >= :since GROUP BY e.day ORDER BY e.day ASC")
    List<Object[]> aggregateDailySince(@Param("since") LocalDate since);

    @Query("SELECT e.path, COUNT(e), COUNT(DISTINCT e.visitorHash) FROM PageviewEvent e WHERE e.day >= :since GROUP BY e.path ORDER BY COUNT(e) DESC")
    List<Object[]> aggregateTopPathsSince(@Param("since") LocalDate since);

    @Query("SELECT e.referrerHost, COUNT(e) FROM PageviewEvent e WHERE e.day >= :since AND e.referrerHost IS NOT NULL GROUP BY e.referrerHost ORDER BY COUNT(e) DESC")
    List<Object[]> aggregateTopReferrersSince(@Param("since") LocalDate since);
}
