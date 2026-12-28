package com.labslot.analytics;

import java.time.LocalDate;

import com.labslot.analytics.AnalyticsDtos.HitRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnalyticsServiceTest {

    @Test
    void ignoresBotsAndAdminRoute() {
        var eventRepo = mock(PageviewEventRepository.class);
        var dailyRepo = mock(DailyPageStatsJdbcRepository.class);
        var service = new AnalyticsService(eventRepo, dailyRepo, "secret", "fixed-salt");

        assertThat(service.recordHit(new HitRequest("/", null, "v1"), "1.1.1.1", "Googlebot/2.1")).isFalse();
        assertThat(service.recordHit(new HitRequest("/", null, "v1"), "1.1.1.1", "UptimeRobot/2.0")).isFalse();
        assertThat(service.recordHit(new HitRequest("/wp-ops-stats", null, "v1"), "1.1.1.1", "Mozilla/5.0 Chrome/131")).isFalse();
        assertThat(service.recordHit(new HitRequest("/sitemap.xml", null, "v1"), "1.1.1.1", "Mozilla/5.0 Chrome/131")).isFalse();
        assertThat(service.recordHit(new HitRequest("/robots.txt", null, "v1"), "1.1.1.1", "Mozilla/5.0 Chrome/131")).isFalse();

        verify(eventRepo, never()).save(any());
        verify(dailyRepo, never()).upsertHit(any(), any(), eq(true));
    }

    @Test
    void stripsQueryCodesHashesDailyAndCountsUniqueOncePerDay() {
        var eventRepo = mock(PageviewEventRepository.class);
        var dailyRepo = mock(DailyPageStatsJdbcRepository.class);
        var service = new AnalyticsService(eventRepo, dailyRepo, "secret", "fixed-salt");

        assertThat(service.normalizePath("/drop?code=WP-SECRET-99#top")).isEqualTo("/drop");
        assertThat(service.extractReferrerHost("https://www.reddit.com/r/sideproject")).isEqualTo("reddit.com");
        assertThat(service.extractReferrerHost("https://workpilotwp.in/tools")).isNull();

        when(eventRepo.existsByDayAndVisitorHash(any(LocalDate.class), any())).thenReturn(false, true);
        String ua = "Mozilla/5.0 (Windows NT 10.0) Chrome/131.0";

        assertThat(service.recordHit(new HitRequest("/forms?preset=internship", "https://t.co/xyz", "vid-1"), "1.2.3.4", ua)).isTrue();
        assertThat(service.recordHit(new HitRequest("/studio", "https://t.co/xyz", "vid-1"), "1.2.3.4", ua)).isTrue();
        assertThat(service.recordHit(new HitRequest("/d/482910", "https://t.co/xyz", "vid-1"), "1.2.3.4", ua)).isTrue();

        verify(dailyRepo).upsertHit(any(LocalDate.class), eq("/forms"), eq(true));
        verify(dailyRepo).upsertHit(any(LocalDate.class), eq("/studio"), eq(false));
        verify(dailyRepo).upsertHit(any(LocalDate.class), eq("/d/[redacted]"), eq(false));
    }

    @Test
    void constantTimeAdminKeyCheck() {
        var service = new AnalyticsService(mock(PageviewEventRepository.class), mock(DailyPageStatsJdbcRepository.class), "my-ops-key", "salt");
        assertThat(service.isAdminConfigured()).isTrue();
        assertThat(service.isAdminKeyValid("my-ops-key")).isTrue();
        assertThat(service.isAdminKeyValid("wrong")).isFalse();
        assertThat(service.isAdminKeyValid("")).isFalse();
    }

    @Test
    void deduplicatesRapidDoubleMountWithinTwoSeconds() {
        var eventRepo = mock(PageviewEventRepository.class);
        var dailyRepo = mock(DailyPageStatsJdbcRepository.class);
        var service = new AnalyticsService(eventRepo, dailyRepo, "secret", "fixed-salt");
        String ua = "Mozilla/5.0 (Windows NT 10.0) Chrome/131.0";

        assertThat(service.recordHit(new HitRequest("/forms", null, "vid-99"), "1.2.3.4", ua)).isTrue();
        assertThat(service.recordHit(new HitRequest("/forms", null, "vid-99"), "1.2.3.4", ua)).isFalse();
    }
}
