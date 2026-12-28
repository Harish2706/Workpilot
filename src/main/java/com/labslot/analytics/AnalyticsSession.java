package com.labslot.analytics;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "analytics_sessions")
public class AnalyticsSession {

    @Id
    @Column(name = "session_id", nullable = false, length = 64)
    private String sessionId;

    @Column(nullable = false)
    private LocalDate day;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "stable_visitor_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String stableVisitorHash;

    @Column(name = "entry_path", nullable = false, length = 120)
    private String entryPath;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    protected AnalyticsSession() {
    }

    public AnalyticsSession(
            String sessionId,
            LocalDate day,
            String stableVisitorHash,
            String entryPath,
            int durationSeconds,
            Instant startedAt,
            Instant lastSeenAt
    ) {
        this.sessionId = sessionId;
        this.day = day;
        this.stableVisitorHash = stableVisitorHash;
        this.entryPath = entryPath;
        this.durationSeconds = durationSeconds;
        this.startedAt = startedAt;
        this.lastSeenAt = lastSeenAt;
    }

    public void updateEngagement(int nextDurationSeconds, Instant now) {
        if (nextDurationSeconds > this.durationSeconds) {
            this.durationSeconds = nextDurationSeconds;
        }
        this.lastSeenAt = now;
    }

    public String getSessionId() { return sessionId; }
    public LocalDate getDay() { return day; }
    public String getStableVisitorHash() { return stableVisitorHash; }
    public String getEntryPath() { return entryPath; }
    public int getDurationSeconds() { return durationSeconds; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
}
