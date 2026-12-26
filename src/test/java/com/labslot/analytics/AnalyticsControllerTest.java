package com.labslot.analytics;

import java.util.List;

import com.labslot.analytics.AnalyticsDtos.DailyPoint;
import com.labslot.analytics.AnalyticsDtos.PathStat;
import com.labslot.analytics.AnalyticsDtos.SummaryResponse;
import com.labslot.analytics.AnalyticsDtos.Totals;
import com.labslot.common.CorsConfig;
import com.labslot.common.GlobalExceptionHandler;
import com.labslot.common.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalyticsController.class)
@Import({CorsConfig.class, GlobalExceptionHandler.class})
class AnalyticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnalyticsService analyticsService;

    @MockitoBean
    private RequestRateLimiter rateLimiter;

    @Test
    void postHitReturns204NoContent() throws Exception {
        doNothing().when(rateLimiter).checkKey(anyString(), anyInt(), anyString());

        mockMvc.perform(post("/api/analytics/hit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("User-Agent", "Mozilla/5.0 Chrome/131")
                        .content("{\"path\":\"/tools\",\"referrer\":\"https://reddit.com\",\"vid\":\"abc\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void summaryEnforces401Missing403InvalidAnd200ValidAdminKey() throws Exception {
        when(analyticsService.isAdminConfigured()).thenReturn(true);
        when(analyticsService.isAdminKeyValid("bad")).thenReturn(false);
        when(analyticsService.isAdminKeyValid("valid-key")).thenReturn(true);
        when(analyticsService.getSummary(7)).thenReturn(new SummaryResponse(
                7,
                new Totals(12, 5),
                new Totals(80, 34),
                List.of(new DailyPoint("2026-12-26", 12, 5)),
                List.of(new PathStat("/", 40, 20)),
                List.of()
        ));

        mockMvc.perform(get("/api/admin/analytics/summary?days=7"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/analytics/summary?days=7").header("X-Admin-Key", "bad"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/analytics/summary?days=7").header("X-Admin-Key", "valid-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.today.pageviews").value(12))
                .andExpect(jsonPath("$.rangeTotals.uniqueVisitors").value(34))
                .andExpect(jsonPath("$.topPaths[0].path").value("/"));
    }
}
