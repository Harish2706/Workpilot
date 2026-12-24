package com.labslot.workflow;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "step_memo_cache")
public class StepMemoCache {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "cache_key", nullable = false, length = 64, columnDefinition = "char(64)")
    private String cacheKey;

    @Column(name = "tool_id", nullable = false, length = 64)
    private String toolId;

    @Column(name = "tool_version", nullable = false, length = 24)
    private String toolVersion;

    @Column(name = "output_storage_key", nullable = false, length = 512)
    private String outputStorageKey;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_json", nullable = false, columnDefinition = "jsonb")
    private String validationJson;

    @Column(name = "hit_count", nullable = false)
    private int hitCount;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected StepMemoCache() {
    }

    public StepMemoCache(
            UUID workspaceId,
            String cacheKey,
            String toolId,
            String toolVersion,
            String outputStorageKey,
            String fileName,
            String mimeType,
            long sizeBytes,
            String sha256,
            String validationJson,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.workspaceId = workspaceId;
        this.cacheKey = cacheKey;
        this.toolId = toolId;
        this.toolVersion = toolVersion;
        this.outputStorageKey = outputStorageKey;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.validationJson = validationJson != null ? validationJson : "{}";
        this.hitCount = 0;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public void recordHit() {
        this.hitCount++;
    }

    public Long getId() { return id; }
    public UUID getWorkspaceId() { return workspaceId; }
    public String getCacheKey() { return cacheKey; }
    public String getToolId() { return toolId; }
    public String getToolVersion() { return toolVersion; }
    public String getOutputStorageKey() { return outputStorageKey; }
    public String getFileName() { return fileName; }
    public String getMimeType() { return mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getSha256() { return sha256; }
    public String getValidationJson() { return validationJson; }
    public int getHitCount() { return hitCount; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
