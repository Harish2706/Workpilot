package com.labslot.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import com.labslot.common.BadRequestException;
import com.labslot.file.FilenameSanitizer;

public class ToolExecutionContext {

    private final List<ToolInput> inputs;
    private final Map<String, Object> params;
    private final Path workDir;
    private final BooleanSupplier cancelled;

    public ToolExecutionContext(
            List<ToolInput> inputs,
            Map<String, Object> params,
            Path workDir,
            BooleanSupplier cancelled
    ) {
        this.inputs = inputs;
        this.params = params != null ? params : Map.of();
        this.workDir = workDir;
        this.cancelled = cancelled != null ? cancelled : () -> false;
    }

    public List<ToolInput> inputs() {
        return inputs;
    }

    public Map<String, Object> params() {
        return params;
    }

    public Path workDir() {
        return workDir;
    }

    public boolean isCancelled() {
        return cancelled.getAsBoolean();
    }

    public void checkCancelled() {
        if (isCancelled()) {
            throw new IllegalStateException("Workflow execution cancelled");
        }
    }

    public String stringParam(String name, String defaultValue) {
        Object value = params.get(name);
        if (value == null) {
            return defaultValue;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? defaultValue : text;
    }

    public String outputNameParam(String defaultName, String requiredExtension) {
        String raw = stringParam("outputFileName", defaultName);
        String sanitized = FilenameSanitizer.sanitize(raw, defaultName);
        if (requiredExtension != null && !requiredExtension.isBlank()) {
            String ext = requiredExtension.startsWith(".") ? requiredExtension : "." + requiredExtension;
            if (!sanitized.toLowerCase().endsWith(ext.toLowerCase())) {
                sanitized = FilenameSanitizer.stripExtension(sanitized) + ext;
            }
        }
        return sanitized;
    }

    public Integer intParam(String name, Integer defaultValue) {
        Object value = params.get(name);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Parameter '" + name + "' must be an integer");
        }
    }

    public Long longParam(String name, Long defaultValue) {
        Object value = params.get(name);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Parameter '" + name + "' must be a number");
        }
    }
}
