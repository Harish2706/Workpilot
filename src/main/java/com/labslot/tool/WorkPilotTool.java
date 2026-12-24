package com.labslot.tool;

import java.util.List;
import java.util.Map;

public interface WorkPilotTool {

    ToolDescriptor descriptor();

    default String toolVersion() {
        return "1.0";
    }

    void validate(List<ToolInput> inputs, Map<String, Object> params);

    ToolResult execute(ToolExecutionContext context) throws Exception;
}
