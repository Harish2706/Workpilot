package com.labslot.tool;

import java.util.List;
import java.util.Map;

public record ToolResult(
        List<ToolOutput> outputs,
        Map<String, Object> summary,
        List<String> warnings
) {
    public static ToolResult of(List<ToolOutput> outputs, Map<String, Object> summary) {
        return new ToolResult(outputs, summary, List.of());
    }
}
