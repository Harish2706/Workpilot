package com.labslot.analytics;

import java.time.Instant;
import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    public record HitRequest(String path, String referrer, String vid, String sessionId) {
        public HitRequest(String path, String referrer, String vid) {
            this(path, referrer, vid, null);
        }
    }

    public record SessionEventRequest(String type, String vid, String sessionId, String path, Integer durationSeconds) {
    }

    public record Totals(
            long pageviews,
            long uniqueVisitors,
            long returningVisitors,
            Double avgSessionSeconds
    ) {
        public Totals(long pageviews, long uniqueVisitors) {
            this(pageviews, uniqueVisitors, 0L, null);
        }
    }

    public record DailyPoint(
            String day,
            long pageviews,
            long uniqueVisitors,
            long returningVisitors,
            Double avgSessionSeconds
    ) {
        public DailyPoint(String day, long pageviews, long uniqueVisitors) {
            this(day, pageviews, uniqueVisitors, 0L, null);
        }
    }

    public record PathStat(String path, long pageviews, long uniqueVisitors) {
    }

    public record ReferrerStat(String referrerHost, long hits) {
    }

    public record SummaryResponse(
            int days,
            Totals today,
            Totals rangeTotals,
            List<DailyPoint> dailySeries,
            List<PathStat> topPaths,
            List<ReferrerStat> topReferrers,
            long botHitsToday,
            long botHitsRange
    ) {
        public SummaryResponse(
                int days,
                Totals today,
                Totals rangeTotals,
                List<DailyPoint> dailySeries,
                List<PathStat> topPaths,
                List<ReferrerStat> topReferrers
        ) {
            this(days, today, rangeTotals, dailySeries, topPaths, topReferrers, 0L, 0L);
        }
    }

    public record ReviewItem(
            Long id,
            Integer rating,
            String message,
            String pageUrl,
            Instant createdAt
    ) {
    }

    public record ReviewsResponse(
            long totalReviews,
            Double averageRating,
            List<ReviewItem> items
    ) {
    }
}
