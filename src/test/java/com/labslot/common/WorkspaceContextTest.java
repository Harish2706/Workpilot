package com.labslot.common;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceContextTest {

    @Test
    void parsesValidUuid() {
        UUID id = UUID.randomUUID();
        assertThat(WorkspaceContext.parseWorkspaceId("  " + id + " ")).isEqualTo(id);
    }

    @Test
    void rejectsMissingOrBlankHeader() {
        assertThatThrownBy(() -> WorkspaceContext.parseWorkspaceId(null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(WorkspaceContext.HEADER_NAME);
        assertThatThrownBy(() -> WorkspaceContext.parseWorkspaceId("   "))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsMalformedUuid() {
        assertThatThrownBy(() -> WorkspaceContext.parseWorkspaceId("not-a-uuid"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("valid UUID");
    }
}
