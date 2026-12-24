package com.labslot.file;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public record FileResponse(
        Long id,
        String originalName,
        String detectedMime,
        String fileExtension,
        long sizeBytes,
        String status,
        JsonNode metadata,
        Instant expiresAt,
        Instant createdAt
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static FileResponse from(UploadedFile file) {
        JsonNode metadata;
        try {
            metadata = MAPPER.readTree(file.getMetadataJson());
        } catch (Exception ex) {
            metadata = MAPPER.createObjectNode();
        }
        return new FileResponse(
                file.getId(),
                file.getOriginalName(),
                file.getDetectedMime(),
                file.getFileExtension(),
                file.getSizeBytes(),
                file.getStatus().name(),
                metadata,
                file.getExpiresAt(),
                file.getCreatedAt()
        );
    }
}
