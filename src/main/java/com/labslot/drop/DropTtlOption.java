package com.labslot.drop;

import java.time.Duration;
import java.util.Locale;

import com.labslot.common.BadRequestException;

public enum DropTtlOption {
    ONE_HOUR("1h", Duration.ofHours(1), null),
    ONE_DAY("24h", Duration.ofHours(24), null),
    SEVEN_DAYS("7d", Duration.ofDays(7), null),
    BURN_AFTER_READ("burn", Duration.ofHours(24), 1);

    private final String apiValue;
    private final Duration duration;
    private final Integer maxReads;

    DropTtlOption(String apiValue, Duration duration, Integer maxReads) {
        this.apiValue = apiValue;
        this.duration = duration;
        this.maxReads = maxReads;
    }

    public String apiValue() {
        return apiValue;
    }

    public Duration duration() {
        return duration;
    }

    public Integer maxReads() {
        return maxReads;
    }

    public static DropTtlOption fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return ONE_DAY;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "1h", "1hr", "hour" -> ONE_HOUR;
            case "24h", "1d", "day" -> ONE_DAY;
            case "7d", "week" -> SEVEN_DAYS;
            case "burn", "burn-after-read", "once", "1read" -> BURN_AFTER_READ;
            default -> throw new BadRequestException(
                    "Unsupported expiry option '" + raw + "'. Allowed: 1h, 24h, 7d, burn.");
        };
    }
}
