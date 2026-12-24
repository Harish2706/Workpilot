package com.labslot.drop;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class DropDtos {

    private DropDtos() {
    }

    public record CreateDropRequest(
            @NotBlank(message = "content is required")
            String content,
            @Size(max = 180, message = "title must be 180 characters or fewer")
            String title,
            String format,
            @Size(max = 128, message = "passphrase must be 128 characters or fewer")
            String passphrase,
            String ttl
    ) {
    }

    public record CreateDropResponse(
            String code,
            String sharePath,
            String title,
            String filename,
            String format,
            String dropKind,
            String mimeType,
            long sizeBytes,
            String sha256,
            boolean encrypted,
            boolean burnAfterRead,
            Integer maxReads,
            Instant expiresAt,
            Instant createdAt,
            List<String> privacyWarnings
    ) {
        public CreateDropResponse(
                String code,
                String sharePath,
                String title,
                String filename,
                String format,
                String dropKind,
                String mimeType,
                long sizeBytes,
                String sha256,
                boolean encrypted,
                boolean burnAfterRead,
                Integer maxReads,
                Instant expiresAt,
                Instant createdAt
        ) {
            this(code, sharePath, title, filename, format, dropKind, mimeType, sizeBytes,
                    sha256, encrypted, burnAfterRead, maxReads, expiresAt, createdAt, List.of());
        }
    }

    public record DropMetaResponse(
            String code,
            String title,
            String filename,
            String format,
            String dropKind,
            String mimeType,
            long sizeBytes,
            String sha256,
            boolean encrypted,
            boolean burnAfterRead,
            Integer remainingReads,
            Instant expiresAt,
            Instant createdAt
    ) {
    }

    public record RetrieveDropRequest(
            @NotBlank(message = "code is required")
            String code,
            String passphrase
    ) {
    }

    public record RetrieveDropResponse(
            String code,
            String title,
            String filename,
            String format,
            String dropKind,
            String mimeType,
            String content,
            long sizeBytes,
            String sha256,
            boolean encrypted,
            boolean burnAfterRead,
            Integer remainingReads,
            Instant expiresAt,
            String actionToken
    ) {
    }

    public record DropActionRequest(
            @NotBlank(message = "code is required")
            String code,
            String passphrase,
            String actionToken
    ) {
    }

    public record DownloadedDrop(
            byte[] bytes,
            String filename,
            String mimeType,
            String sha256
    ) {
    }
}
