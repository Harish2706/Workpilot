package com.labslot.artifact;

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
@Table(name = "artifacts")
public class Artifact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "execution_id", nullable = false)
    private Long executionId;

    @Column(name = "step_node_id", nullable = false, length = 64)
    private String stepNodeId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @Column(name = "is_final", nullable = false)
    private boolean isFinal;

    @Column(name = "validation_status", nullable = false, length = 24)
    private String validationStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_json", nullable = false, columnDefinition = "jsonb")
    private String validationJson;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Artifact() {
    }

    public Artifact(
            UUID workspaceId,
            Long executionId,
            String stepNodeId,
            String fileName,
            String mimeType,
            long sizeBytes,
            String sha256,
            String storageKey,
            boolean isFinal,
            String validationStatus,
            String validationJson,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.workspaceId = workspaceId;
        this.executionId = executionId;
        this.stepNodeId = stepNodeId;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.storageKey = storageKey;
        this.isFinal = isFinal;
        this.validationStatus = validationStatus;
        this.validationJson = validationJson != null ? validationJson : "{}";
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public UUID getWorkspaceId() { return workspaceId; }
    public Long getExecutionId() { return executionId; }
    public String getStepNodeId() { return stepNodeId; }
    public String getFileName() { return fileName; }
    public String getMimeType() { return mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getSha256() { return sha256; }
    public String getStorageKey() { return storageKey; }
    public boolean isFinal() { return isFinal; }
    public String getValidationStatus() { return validationStatus; }
    public String getValidationJson() { return validationJson; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
