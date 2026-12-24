package com.labslot.common;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lightweight per-IP sliding-window rate limiter guarding CPU/RAM-heavy upload
 * and workflow execution endpoints on Render's 512 MB free tier.
 */
@Component
public class RequestRateLimiter {

    private static final long WINDOW_SECONDS = 60;

    private final int uploadsPerMinute;
    private final int runsPerMinute;
    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public RequestRateLimiter(
            @Value("${app.ratelimit.uploads-per-min:20}") int uploadsPerMinute,
            @Value("${app.ratelimit.runs-per-min:30}") int runsPerMinute
    ) {
        this.uploadsPerMinute = Math.max(1, uploadsPerMinute);
        this.runsPerMinute = Math.max(1, runsPerMinute);
    }

    public void checkUpload(HttpServletRequest request) {
        enforce("upload:" + clientIp(request), uploadsPerMinute,
                "Too many file uploads. Please wait a moment and try again.");
    }

    public void checkRun(HttpServletRequest request) {
        enforce("run:" + clientIp(request), runsPerMinute,
                "Too many workflow requests. Please wait a moment and try again.");
    }

    public void checkKey(String bucketKey, int maxPerMinute, String message) {
        enforce(bucketKey, maxPerMinute, message);
    }

    private void enforce(String key, int maxPerWindow, String message) {
        long nowSec = Instant.now().getEpochSecond();
        long cutoff = nowSec - WINDOW_SECONDS;

        Deque<Long> hits = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() < cutoff) {
                hits.removeFirst();
            }
            if (hits.size() >= maxPerWindow) {
                throw new TooManyRequestsException(message);
            }
            hits.addLast(nowSec);
        }
        if (buckets.size() > 5000) {
            buckets.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    return e.getValue().isEmpty() || e.getValue().peekLast() < cutoff;
                }
            });
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String addr = request.getRemoteAddr();
        return (addr == null || addr.isBlank()) ? "unknown" : addr;
    }
}
