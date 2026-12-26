package com.labslot.analytics;

import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    public record HitRequest(String path, String referrer, String vid) {
    }

    public record Totals(long pageviews, long uniqueVisitors) {
    }

    public record DailyPoint(String day, long pageviews, long uniqueVisitors) {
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
            List<ReferrerStat> topReferrers
    ) {
    }
}
