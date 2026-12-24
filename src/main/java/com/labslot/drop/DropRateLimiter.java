package com.labslot.drop;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.labslot.common.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DropRateLimiter {

    private static final long WINDOW_SECONDS = 60L;

    private final int maxAttemptsPerMinute;
    private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public DropRateLimiter(@Value("${app.drop.rate-limit-per-minute:20}") int maxAttemptsPerMinute) {
        this.maxAttemptsPerMinute = Math.max(1, maxAttemptsPerMinute);
    }

    public void checkAllowed(String key) {
        String safeKey = (key == null || key.isBlank()) ? "unknown" : key;
        long now = Instant.now().getEpochSecond();
        long cutoff = now - WINDOW_SECONDS;

        Deque<Long> hits = buckets.computeIfAbsent(safeKey, k -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
                hits.pollFirst();
            }
            if (hits.size() >= maxAttemptsPerMinute) {
                throw new TooManyRequestsException(
                        "Too many Quick Drop requests. Please wait a minute and try again.");
            }
            hits.addLast(now);
        }

        // Prevent unbounded map growth on free tier.
        if (buckets.size() > 5_000) {
            buckets.entrySet().removeIf(entry -> {
                Deque<Long> d = entry.getValue();
                synchronized (d) {
                    while (!d.isEmpty() && d.peekFirst() <= cutoff) {
                        d.pollFirst();
                    }
                    return d.isEmpty();
                }
            });
        }
    }
}
