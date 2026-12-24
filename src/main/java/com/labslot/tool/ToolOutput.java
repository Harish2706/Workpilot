package com.labslot.tool;

import java.nio.file.Path;
import java.util.Map;

public record ToolOutput(
        Path path,
        String fileName,
        String mimeType,
        Map<String, Object> metadata
) {
}
