package com.labslot.analytics;

import com.labslot.analytics.AnalyticsDtos.HitRequest;
import com.labslot.analytics.AnalyticsDtos.SummaryResponse;
import com.labslot.common.RequestRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AnalyticsController {

    private static final int MAX_HITS_PER_MINUTE = 60;

    private final AnalyticsService analyticsService;
    private final RequestRateLimiter rateLimiter;

    public AnalyticsController(AnalyticsService analyticsService, RequestRateLimiter rateLimiter) {
        this.analyticsService = analyticsService;
        this.rateLimiter = rateLimiter;
    }

    /** Public write-only hit endpoint; silently skips bots and never stores raw IPs or query strings. */
    @PostMapping("/analytics/hit")
    public ResponseEntity<Void> recordHit(
            @RequestBody(required = false) HitRequest request,
            HttpServletRequest servletRequest
    ) {
        String ip = extractClientIp(servletRequest);
        rateLimiter.checkKey("analytics-hit:" + ip, MAX_HITS_PER_MINUTE,
                "Too many analytics events.");
        String ua = servletRequest.getHeader("User-Agent");
        analyticsService.recordHit(request, ip, ua);
        return ResponseEntity.noContent().build();
    }

    /** Owner-only analytics summary gated strictly by X-Admin-Key matching ADMIN_ANALYTICS_KEY. */
    @GetMapping("/admin/analytics/summary")
    public ResponseEntity<SummaryResponse> summary(
            @RequestParam(defaultValue = "7") int days,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader
    ) {
        if (!analyticsService.isAdminConfigured()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (adminKeyHeader == null || adminKeyHeader.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!analyticsService.isAdminKeyValid(adminKeyHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(analyticsService.getSummary(days));
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String addr = request.getRemoteAddr();
        return (addr == null || addr.isBlank()) ? "unknown" : addr;
    }
}
