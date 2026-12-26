package com.labslot.analytics;

import java.time.LocalDate;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DailyPageStatsJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public DailyPageStatsJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsertHit(LocalDate day, String path, boolean isNewUniqueVisitor) {
        long uniqueIncrement = isNewUniqueVisitor ? 1L : 0L;
        jdbcTemplate.update("""
                INSERT INTO daily_page_stats (day, path, pageviews, unique_visitors)
                VALUES (?, ?, 1, ?)
                ON CONFLICT (day, path) DO UPDATE
                SET pageviews = daily_page_stats.pageviews + 1,
                    unique_visitors = daily_page_stats.unique_visitors + ?
                """, day, path, uniqueIncrement, uniqueIncrement);
    }
}
