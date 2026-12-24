package com.labslot.workflow;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkflowPlan(
        String schemaVersion,
        String title,
        String plannerSource,
        boolean requiresApproval,
        List<PlanInput> inputs,
        List<PlanNode> nodes,
        List<String> finalOutputs,
        Double confidence,
        List<MissingParam> missingParams,
        List<RationaleEntry> rationale,
        List<SlotMeta> slots
) {
    public static final String CURRENT_VERSION = "1.0";

    public WorkflowPlan(
            String schemaVersion,
            String title,
            String plannerSource,
            boolean requiresApproval,
            List<PlanInput> inputs,
            List<PlanNode> nodes,
            List<String> finalOutputs
    ) {
        this(schemaVersion, title, plannerSource, requiresApproval, inputs, nodes, finalOutputs,
                0.95, List.of(), List.of(), List.of());
    }

    public WorkflowPlan(
            String schemaVersion,
            String title,
            String plannerSource,
            boolean requiresApproval,
            List<PlanInput> inputs,
            List<PlanNode> nodes,
            List<String> finalOutputs,
            Double confidence,
            List<MissingParam> missingParams
    ) {
        this(schemaVersion, title, plannerSource, requiresApproval, inputs, nodes, finalOutputs,
                confidence, missingParams, List.of(), List.of());
    }

    public record PlanInput(String ref, String role) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlanNode(
            String id,
            String tool,
            String label,
            List<String> dependsOn,
            List<String> inputRefs,
            Map<String, Object> params,
            RetrySpec retry,
            Integer timeoutSeconds,
            String onFailure,
            List<AssertionSpec> assertions
    ) {
        public PlanNode(
                String id,
                String tool,
                String label,
                List<String> dependsOn,
                List<String> inputRefs,
                Map<String, Object> params,
                RetrySpec retry,
                Integer timeoutSeconds,
                String onFailure
        ) {
            this(id, tool, label, dependsOn, inputRefs, params, retry, timeoutSeconds, onFailure, List.of());
        }
    }

    public record RetrySpec(int maxAttempts, long backoffMs) {
    }

    public record MissingParam(String nodeId, String param, String label, String type, String hint) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AssertionSpec(
            String metric,
            String op,
            double target,
            String fallbackTool,
            Map<String, Object> fallbackParams,
            String description
    ) {
    }

    public record RationaleEntry(String nodeId, String tool, String reason) {
    }

    public record SlotMeta(String name, String status, String value, String reason) {
    }
}
