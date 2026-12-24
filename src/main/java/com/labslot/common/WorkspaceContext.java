package com.labslot.common;

import java.util.UUID;

public final class WorkspaceContext {

    public static final String HEADER_NAME = "X-Workspace-Id";

    private WorkspaceContext() {
    }

    public static UUID parseWorkspaceId(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new BadRequestException("Missing required header: " + HEADER_NAME);
        }
        try {
            return UUID.fromString(headerValue.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Header " + HEADER_NAME + " must be a valid UUID");
        }
    }
}
