package com.labslot.feedback;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "feedback")
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rating")
    private Integer rating;

    @Column(name = "message", nullable = false, length = 1000)
    private String message;

    @Column(name = "page_url", length = 255)
    private String pageUrl;

    @Column(name = "archived", nullable = false)
    private boolean archived;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Feedback() {
    }

    public Feedback(Integer rating, String message, String pageUrl, Instant createdAt) {
        this.rating = rating;
        this.message = message;
        this.pageUrl = pageUrl;
        this.archived = false;
        this.createdAt = createdAt;
    }

    public void archive() {
        this.archived = true;
    }

    public Long getId() { return id; }
    public Integer getRating() { return rating; }
    public String getMessage() { return message; }
    public String getPageUrl() { return pageUrl; }
    public boolean isArchived() { return archived; }
    public Instant getCreatedAt() { return createdAt; }
}
