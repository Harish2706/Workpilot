package com.labslot.feedback;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import com.labslot.common.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FeedbackRateLimiter {

    private static final long WINDOW_SECONDS = 600; // 10 minutes

    private final int maxPerWindow;
    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public FeedbackRateLimiter(@Value("${app.feedback.max-per-10min:5}") int maxPerWindow) {
        this.maxPerWindow = Math.max(1, maxPerWindow);
    }

    public void checkAllowed(String clientIp) {
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp;
        long nowSec = Instant.now().getEpochSecond();
        long cutoff = nowSec - WINDOW_SECONDS;

        Deque<Long> hits = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() < cutoff) {
                hits.removeFirst();
            }
            if (hits.size() >= maxPerWindow) {
                throw new TooManyRequestsException("Too many comments submitted. Please try again in a few minutes.");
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
}
