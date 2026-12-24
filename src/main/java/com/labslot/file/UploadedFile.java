package com.labslot.file;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "uploaded_files")
public class UploadedFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    @Column(name = "detected_mime", nullable = false, length = 120)
    private String detectedMime;

    @Column(name = "file_extension", nullable = false, length = 20)
    private String fileExtension;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata_json", nullable = false, columnDefinition = "jsonb")
    private String metadataJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private FileStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UploadedFile() {
    }

    public UploadedFile(
            UUID workspaceId,
            String originalName,
            String detectedMime,
            String fileExtension,
            long sizeBytes,
            String sha256,
            String storageKey,
            String metadataJson,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.workspaceId = workspaceId;
        this.originalName = originalName;
        this.detectedMime = detectedMime;
        this.fileExtension = fileExtension;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.storageKey = storageKey;
        this.metadataJson = metadataJson != null ? metadataJson : "{}";
        this.status = FileStatus.READY;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public void markDeleted() {
        this.status = FileStatus.DELETED;
    }

    public void markExpired() {
        this.status = FileStatus.EXPIRED;
    }

    public Long getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getOriginalName() {
        return originalName;
    }

    public String getDetectedMime() {
        return detectedMime;
    }

    public String getFileExtension() {
        return fileExtension;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public FileStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
