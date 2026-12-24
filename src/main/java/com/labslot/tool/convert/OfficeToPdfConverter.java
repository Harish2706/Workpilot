package com.labslot.tool.convert;

import java.nio.file.Path;

import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;

public interface OfficeToPdfConverter {

    String engineName();

    boolean isAvailable();

    void convert(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception;
}
