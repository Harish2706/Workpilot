package com.labslot.tool;

import java.util.List;

public record ToolDescriptor(
        String name,
        String category,
        String label,
        String description,
        List<String> acceptedExtensions,
        List<String> acceptedMimeTypes,
        List<String> outputMimeTypes,
        int minInputs,
        int maxInputs,
        List<ParamSpec> parameters,
        String outputDescription,
        int popularityRank
) {
    public ToolDescriptor(
            String name,
            String category,
            String label,
            String description,
            List<String> acceptedExtensions,
            List<String> acceptedMimeTypes,
            List<String> outputMimeTypes,
            int minInputs,
            int maxInputs,
            List<ParamSpec> parameters,
            String outputDescription
    ) {
        this(name, category, label, description, acceptedExtensions, acceptedMimeTypes,
                outputMimeTypes, minInputs, maxInputs, parameters, outputDescription, 999);
    }

    /** Backwards-compatible convenience constructor when outputMimeTypes is empty/metadata-only. */
    public ToolDescriptor(
            String name,
            String category,
            String label,
            String description,
            List<String> acceptedExtensions,
            List<String> acceptedMimeTypes,
            int minInputs,
            int maxInputs,
            List<ParamSpec> parameters,
            String outputDescription
    ) {
        this(name, category, label, description, acceptedExtensions, acceptedMimeTypes,
                List.of(), minInputs, maxInputs, parameters, outputDescription, 999);
    }

    public ToolDescriptor withPopularityRank(int rank) {
        return new ToolDescriptor(name, category, label, description, acceptedExtensions,
                acceptedMimeTypes, outputMimeTypes, minInputs, maxInputs, parameters,
                outputDescription, rank);
    }

    public record ParamSpec(
            String name,
            String type,
            String label,
            boolean required,
            Object defaultValue,
            String description
    ) {
    }
}
