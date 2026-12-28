package com.labslot.analytics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.analytics.AnalyticsDtos.HitRequest;
import com.labslot.analytics.AnalyticsDtos.ReviewsResponse;
import com.labslot.analytics.AnalyticsDtos.SessionEventRequest;
import com.labslot.analytics.AnalyticsDtos.SummaryResponse;
import com.labslot.common.RequestRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    private static final int MAX_SESSION_EVENTS_PER_MINUTE = 60;

    private final AnalyticsService analyticsService;
    private final RequestRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    public AnalyticsController(
            AnalyticsService analyticsService,
            RequestRateLimiter rateLimiter,
            ObjectMapper objectMapper
    ) {
        this.analyticsService = analyticsService;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    /** Neutral first-party collector endpoint (proxied via /wp-metrics) to avoid ad-blocker drops. */
    @PostMapping(value = "/stats/collect", consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_PLAIN_VALUE, MediaType.ALL_VALUE})
    public ResponseEntity<Void> collect(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest servletRequest
    ) {
        String ip = extractClientIp(servletRequest);
        rateLimiter.checkKey("stats-collect:" + ip, MAX_HITS_PER_MINUTE * 2,
                "Too many metrics events.");
        if (rawBody != null && !rawBody.isBlank()) {
            try {
                var node = objectMapper.readTree(rawBody);
                String kind = node.path("kind").asText("hit");
                String ua = servletRequest.getHeader("User-Agent");
                if ("session".equals(kind)) {
                    SessionEventRequest sReq = objectMapper.treeToValue(node, SessionEventRequest.class);
                    analyticsService.recordSessionEvent(sReq, ip, ua);
                } else {
                    HitRequest hReq = objectMapper.treeToValue(node, HitRequest.class);
                    analyticsService.recordHit(hReq, ip, ua);
                }
            } catch (Exception ignored) {
                // Swallow malformed beacons cleanly
            }
        }
        return ResponseEntity.noContent().build();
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

    /** Lightweight session heartbeat/end endpoint; supports both JSON and sendBeacon text/plain payloads. */
    @PostMapping(value = "/analytics/session", consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_PLAIN_VALUE, MediaType.ALL_VALUE})
    public ResponseEntity<Void> recordSession(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest servletRequest
    ) {
        String ip = extractClientIp(servletRequest);
        rateLimiter.checkKey("analytics-session:" + ip, MAX_SESSION_EVENTS_PER_MINUTE,
                "Too many session events.");
        SessionEventRequest parsed = parseSessionBody(rawBody);
        if (parsed != null) {
            analyticsService.recordSessionEvent(parsed, ip, servletRequest.getHeader("User-Agent"));
        }
        return ResponseEntity.noContent().build();
    }

    /** Owner-only analytics summary gated strictly by X-Admin-Key matching ADMIN_ANALYTICS_KEY. */
    @GetMapping("/admin/analytics/summary")
    public ResponseEntity<SummaryResponse> summary(
            @RequestParam(defaultValue = "7") int days,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader
    ) {
        ResponseEntity<Void> authError = checkAdmin(adminKeyHeader);
        if (authError != null) return ResponseEntity.status(authError.getStatusCode()).build();
        return ResponseEntity.ok(analyticsService.getSummary(days));
    }

    /** Owner-only Comments & Reviews list (reads existing feedback table, soft-excluding archived rows). */
    @GetMapping("/admin/analytics/reviews")
    public ResponseEntity<ReviewsResponse> reviews(
            @RequestParam(defaultValue = "all") String filter,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader
    ) {
        ResponseEntity<Void> authError = checkAdmin(adminKeyHeader);
        if (authError != null) return ResponseEntity.status(authError.getStatusCode()).build();
        return ResponseEntity.ok(analyticsService.getReviews(filter));
    }

    /** Owner-only soft archive of a review/comment (preserves row in DB). */
    @DeleteMapping("/admin/analytics/reviews/{id}")
    public ResponseEntity<Void> archiveReview(
            @PathVariable Long id,
            @RequestHeader(value = "X-Admin-Key", required = false) String adminKeyHeader
    ) {
        ResponseEntity<Void> authError = checkAdmin(adminKeyHeader);
        if (authError != null) return authError;
        return analyticsService.archiveReview(id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    private ResponseEntity<Void> checkAdmin(String adminKeyHeader) {
        if (!analyticsService.isAdminConfigured()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (adminKeyHeader == null || adminKeyHeader.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!analyticsService.isAdminKeyValid(adminKeyHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return null;
    }

    private SessionEventRequest parseSessionBody(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) return null;
        try {
            return objectMapper.readValue(rawBody, SessionEventRequest.class);
        } catch (Exception ex) {
            return null;
        }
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
