package com.labslot.planner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.labslot.file.UploadedFile;
import com.labslot.workflow.WorkflowPlan;
import org.springframework.stereotype.Component;

/**
 * Enriches a planned DAG with:
 * 1) Declarative quality gates & fallback routing (e.g. 96 DPI + grayscale retry)
 * 2) Counterfactual "Why this plan" rationale trace
 * 3) Slot confidence metadata (explicit / inferred / missing)
 */
@Component
public class PlanRationaleBuilder {

    private static final Set<String> SENSITIVE_TOOLS = Set.of("redact_pdf", "unlock_pdf");

    public WorkflowPlan enrich(WorkflowPlan plan, List<UploadedFile> files, String prompt) {
        if (plan == null || plan.nodes() == null) {
            return plan;
        }
        String lowerPrompt = prompt == null ? "" : prompt.toLowerCase();
        List<WorkflowPlan.RationaleEntry> rationale = new ArrayList<>();
        List<WorkflowPlan.SlotMeta> slots = new ArrayList<>();
        List<WorkflowPlan.PlanNode> enrichedNodes = new ArrayList<>();
        boolean requiresApproval = plan.requiresApproval();

        boolean hasMerge = plan.nodes().stream().anyMatch(n -> "merge_pdf".equals(n.tool()));
        if (files != null && files.size() > 1 && hasMerge) {
            slots.add(new WorkflowPlan.SlotMeta(
                    "order",
                    "inferred",
                    files.stream().map(UploadedFile::getOriginalName).reduce((a, b) -> a + " → " + b).orElse(""),
                    "Preserved the visual upload/drag order you arranged in the workspace."
            ));
        }

        for (WorkflowPlan.PlanNode node : plan.nodes()) {
            List<WorkflowPlan.AssertionSpec> assertions = new ArrayList<>(
                    node.assertions() != null ? node.assertions() : List.of()
            );
            Map<String, Object> params = node.params() != null ? node.params() : Map.of();

            switch (node.tool()) {
                case "spreadsheet_to_pdf", "document_to_pdf", "presentation_to_pdf", "images_to_pdf", "markdown_to_pdf" -> {
                    if (hasMerge) {
                        rationale.add(new WorkflowPlan.RationaleEntry(
                                node.id(), node.tool(),
                                "Auto-inserted before merge_pdf so mixed file types normalize cleanly to PDF."
                        ));
                    } else {
                        rationale.add(new WorkflowPlan.RationaleEntry(
                                node.id(), node.tool(),
                                "Normalizes the source document into a portable PDF output."
                        ));
                    }
                    if (assertions.isEmpty()) {
                        assertions.add(new WorkflowPlan.AssertionSpec(
                                "page_count", ">=", 1, null, null, "Output PDF must have at least 1 page"
                        ));
                    }
                }
                case "merge_pdf" -> {
                    rationale.add(new WorkflowPlan.RationaleEntry(
                            node.id(), node.tool(),
                            "Combines all normalized PDF inputs sequentially in your chosen order."
                    ));
                    if (assertions.isEmpty()) {
                        assertions.add(new WorkflowPlan.AssertionSpec(
                                "page_count", ">=", 1, null, null, "Merged PDF must contain at least 1 page"
                        ));
                    }
                }
                case "compress_pdf_target" -> {
                    int targetKb = extractInt(params.get("targetKb"), 500);
                    long targetBytes = targetKb * 1024L;
                    boolean explicitTarget = lowerPrompt.contains("kb") || lowerPrompt.contains("mb");
                    slots.add(new WorkflowPlan.SlotMeta(
                            "targetKb",
                            explicitTarget ? "explicit" : "inferred",
                            targetKb + " KB",
                            explicitTarget ? "Parsed directly from your prompt." : "Defaulted to 500 KB portal limit."
                    ));
                    if (assertions.isEmpty()) {
                        Map<String, Object> fallbackParams = new LinkedHashMap<>(params);
                        fallbackParams.put("targetKb", targetKb);
                        fallbackParams.put("dpi", 96);
                        fallbackParams.put("grayscale", true);
                        assertions.add(new WorkflowPlan.AssertionSpec(
                                "size_bytes", "<=", targetBytes,
                                "compress_pdf_target", fallbackParams,
                                "Size <= " + targetKb + " KB (auto-fallback: 96 DPI grayscale)"
                        ));
                    }
                    rationale.add(new WorkflowPlan.RationaleEntry(
                            node.id(), node.tool(),
                            "Tries lossless save first, then attaches a <= " + targetKb
                                    + " KB quality gate with automatic 96 DPI grayscale fallback."
                    ));
                }
                case "extract_pdf_text", "extract_document_text" -> {
                    if (assertions.isEmpty()) {
                        assertions.add(new WorkflowPlan.AssertionSpec(
                                "non_empty_text", "==", 1, null, null, "Extracted text should not be empty"
                        ));
                    }
                    rationale.add(new WorkflowPlan.RationaleEntry(
                            node.id(), node.tool(),
                            "Extracts embedded text layer and validates non-empty output."
                    ));
                }
                case "redact_pdf" -> {
                    requiresApproval = true;
                    rationale.add(new WorkflowPlan.RationaleEntry(
                            node.id(), node.tool(),
                            "Irreversible redaction — gated behind an explicit approval checkpoint."
                    ));
                }
                default -> {
                    if (SENSITIVE_TOOLS.contains(node.tool())) {
                        requiresApproval = true;
                    }
                    rationale.add(new WorkflowPlan.RationaleEntry(
                            node.id(), node.tool(),
                            "Selected to satisfy your requested step: " + node.label()
                    ));
                }
            }

            if (params.containsKey("outputFileName") && params.get("outputFileName") != null
                    && !params.get("outputFileName").toString().isBlank()) {
                slots.add(new WorkflowPlan.SlotMeta(
                        "outputFileName", "explicit", params.get("outputFileName").toString(),
                        "Custom output filename detected from prompt."
                ));
            }
            if (params.containsKey("pageRanges") && params.get("pageRanges") != null) {
                slots.add(new WorkflowPlan.SlotMeta(
                        "pageRanges", "explicit", params.get("pageRanges").toString(),
                        "Page range extracted from prompt."
                ));
            }

            enrichedNodes.add(new WorkflowPlan.PlanNode(
                    node.id(), node.tool(), node.label(), node.dependsOn(), node.inputRefs(),
                    node.params(), node.retry(), node.timeoutSeconds(), node.onFailure(), assertions
            ));
        }

        if (plan.missingParams() != null) {
            for (WorkflowPlan.MissingParam mp : plan.missingParams()) {
                slots.add(new WorkflowPlan.SlotMeta(mp.param(), "missing", "", mp.hint()));
            }
        }

        return new WorkflowPlan(
                plan.schemaVersion(),
                plan.title(),
                plan.plannerSource(),
                requiresApproval,
                plan.inputs(),
                enrichedNodes,
                plan.finalOutputs(),
                plan.confidence(),
                plan.missingParams(),
                rationale,
                slots
        );
    }

    private int extractInt(Object raw, int fallback) {
        if (raw instanceof Number n) {
            return Math.max(10, n.intValue());
        }
        if (raw != null) {
            try {
                return Math.max(10, Integer.parseInt(raw.toString().trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }
}
