package com.labslot.artifact;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public record ArtifactResponse(
        Long id,
        Long executionId,
        String stepNodeId,
        String fileName,
        String mimeType,
        long sizeBytes,
        boolean isFinal,
        String validationStatus,
        JsonNode validation,
        Instant expiresAt,
        Instant createdAt
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static ArtifactResponse from(Artifact artifact) {
        JsonNode validation;
        try {
            validation = MAPPER.readTree(artifact.getValidationJson());
        } catch (Exception ex) {
            validation = MAPPER.createObjectNode();
        }
        return new ArtifactResponse(
                artifact.getId(),
                artifact.getExecutionId(),
                artifact.getStepNodeId(),
                artifact.getFileName(),
                artifact.getMimeType(),
                artifact.getSizeBytes(),
                artifact.isFinal(),
                artifact.getValidationStatus(),
                validation,
                artifact.getExpiresAt(),
                artifact.getCreatedAt()
        );
    }
}
