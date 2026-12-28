package com.labslot.analytics;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "pageview_events")
public class PageviewEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 120)
    private String path;

    @Column(name = "referrer_host", length = 120)
    private String referrerHost;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "visitor_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String visitorHash;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "stable_visitor_hash", length = 64, columnDefinition = "char(64)")
    private String stableVisitorHash;

    @Column(name = "session_id", length = 64)
    private String sessionId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PageviewEvent() {
    }

    public PageviewEvent(LocalDate day, String path, String referrerHost, String visitorHash, Instant createdAt) {
        this(day, path, referrerHost, visitorHash, null, null, createdAt);
    }

    public PageviewEvent(
            LocalDate day,
            String path,
            String referrerHost,
            String visitorHash,
            String stableVisitorHash,
            String sessionId,
            Instant createdAt
    ) {
        this.day = day;
        this.path = path;
        this.referrerHost = referrerHost;
        this.visitorHash = visitorHash;
        this.stableVisitorHash = stableVisitorHash;
        this.sessionId = sessionId;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public LocalDate getDay() { return day; }
    public String getPath() { return path; }
    public String getReferrerHost() { return referrerHost; }
    public String getVisitorHash() { return visitorHash; }
    public String getStableVisitorHash() { return stableVisitorHash; }
    public String getSessionId() { return sessionId; }
    public Instant getCreatedAt() { return createdAt; }
}
