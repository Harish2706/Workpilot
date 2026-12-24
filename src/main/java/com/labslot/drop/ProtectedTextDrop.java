package com.labslot.drop;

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
@Table(name = "protected_text_drops")
public class ProtectedTextDrop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "code_hash", nullable = false, unique = true, length = 64, columnDefinition = "char(64)")
    private String codeHash;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "title", length = 180)
    private String title;

    @Column(name = "filename", nullable = false, length = 255)
    private String filename;

    @Column(name = "format", nullable = false, length = 16)
    private String format;

    @Column(name = "drop_kind", nullable = false, length = 16)
    private String dropKind;

    @Column(name = "compressed", nullable = false)
    private boolean compressed;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @Column(name = "encrypted", nullable = false)
    private boolean encrypted;

    @Column(name = "kdf_salt", length = 64)
    private String kdfSalt;

    @Column(name = "cipher_iv", length = 32)
    private String cipherIv;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "max_reads")
    private Integer maxReads;

    @Column(name = "read_count", nullable = false)
    private int readCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ProtectedTextDrop() {
    }

    public ProtectedTextDrop(
            String codeHash,
            UUID workspaceId,
            String title,
            String filename,
            String format,
            String dropKind,
            boolean compressed,
            String mimeType,
            long sizeBytes,
            String sha256,
            String storageKey,
            boolean encrypted,
            String kdfSalt,
            String cipherIv,
            Instant expiresAt,
            Integer maxReads,
            Instant createdAt
    ) {
        this.codeHash = codeHash;
        this.workspaceId = workspaceId;
        this.title = title;
        this.filename = filename;
        this.format = format;
        this.dropKind = dropKind;
        this.compressed = compressed;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.storageKey = storageKey;
        this.encrypted = encrypted;
        this.kdfSalt = kdfSalt;
        this.cipherIv = cipherIv;
        this.expiresAt = expiresAt;
        this.maxReads = maxReads;
        this.readCount = 0;
        this.createdAt = createdAt;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isBurned() {
        return maxReads != null && readCount >= maxReads;
    }

    public Integer remainingReads() {
        if (maxReads == null) {
            return null;
        }
        return Math.max(0, maxReads - readCount);
    }

    public void incrementReadCount() {
        this.readCount += 1;
    }

    public Long getId() {
        return id;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getTitle() {
        return title;
    }

    public String getFilename() {
        return filename;
    }

    public String getFormat() {
        return format;
    }

    public String getDropKind() {
        return dropKind;
    }

    public boolean isCompressed() {
        return compressed;
    }

    public String getMimeType() {
        return mimeType;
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

    public boolean isEncrypted() {
        return encrypted;
    }

    public String getKdfSalt() {
        return kdfSalt;
    }

    public String getCipherIv() {
        return cipherIv;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Integer getMaxReads() {
        return maxReads;
    }

    public int getReadCount() {
        return readCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
