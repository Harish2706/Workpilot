package com.labslot.tool;

import java.nio.file.Path;

public record ToolInput(
        Path path,
        String fileName,
        String mimeType,
        long sizeBytes
) {
}
