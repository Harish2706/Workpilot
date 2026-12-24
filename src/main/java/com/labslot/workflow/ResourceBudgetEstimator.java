package com.labslot.workflow;

import java.util.List;
import java.util.Map;

import com.labslot.file.UploadedFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Predicts peak RAM and runtime before acquiring a DagExecutor worker slot so
 * Render's 512 MB free tier stays safe from OOM crashes.
 */
@Component
public class ResourceBudgetEstimator {

    private final int maxEstimatedMemoryMb;

    public ResourceBudgetEstimator(
            @Value("${app.execution.max-estimated-memory-mb:320}") int maxEstimatedMemoryMb
    ) {
        this.maxEstimatedMemoryMb = Math.max(64, maxEstimatedMemoryMb);
    }

    public BudgetEstimate estimate(WorkflowPlan plan, List<UploadedFile> files) {
        long totalBytes = 0;
        int totalPages = 0;
        long totalPixels = 0;

        if (files != null) {
            for (UploadedFile file : files) {
                totalBytes += file.getSizeBytes();
                totalPages += extractMetaInt(file.getMetadataJson(), "pageCount");
                int w = extractMetaInt(file.getMetadataJson(), "width");
                int h = extractMetaInt(file.getMetadataJson(), "height");
                if (w > 0 && h > 0) {
                    totalPixels += (long) w * h;
                }
            }
        }

        int baseMb = 48;
        int sizeMb = (int) Math.ceil((totalBytes / (1024.0 * 1024.0)) * 2.5);
        int pageMb = (int) Math.ceil(totalPages * 0.6);
        int pixelMb = (int) Math.ceil((totalPixels / 1_000_000.0) * 4.5);

        int toolOverheadMb = 0;
        int estMs = 400;
        boolean heavyRaster = false;

        if (plan != null && plan.nodes() != null) {
            for (WorkflowPlan.PlanNode node : plan.nodes()) {
                switch (node.tool()) {
                    case "compress_pdf_target", "pdf_to_images", "extract_signature" -> {
                        toolOverheadMb = Math.max(toolOverheadMb, 64);
                        estMs += Math.max(900, totalPages * 180);
                        heavyRaster = true;
                    }
                    case "document_to_pdf", "spreadsheet_to_pdf", "presentation_to_pdf" -> {
                        toolOverheadMb = Math.max(toolOverheadMb, 72);
                        estMs += 1500;
                    }
                    case "merge_pdf" -> {
                        toolOverheadMb = Math.max(toolOverheadMb, 32);
                        estMs += 600 + totalPages * 40;
                    }
                    default -> estMs += 350;
                }
            }
        }

        int peakMb = Math.min(2048, baseMb + sizeMb + pageMb + pixelMb + toolOverheadMb);
        boolean withinBudget = peakMb <= maxEstimatedMemoryMb;
        String tier = peakMb <= 128 ? "LOW" : peakMb <= 240 ? "MEDIUM" : "HIGH";
        String advice = withinBudget
                ? (heavyRaster ? "Uses bounded raster steps to stay within free-tier RAM." : "Safe for free-tier execution.")
                : "Estimated peak RAM (" + peakMb + " MB) exceeds budget (" + maxEstimatedMemoryMb
                        + " MB). Split large PDFs or process fewer files at once.";

        return new BudgetEstimate(peakMb, maxEstimatedMemoryMb, estMs, tier, withinBudget, advice);
    }

    private int extractMetaInt(String metadataJson, String field) {
        if (metadataJson == null || metadataJson.isBlank()) {
            return 0;
        }
        String needle = "\"" + field + "\":";
        int idx = metadataJson.indexOf(needle);
        if (idx < 0) return 0;
        int start = idx + needle.length();
        while (start < metadataJson.length() && Character.isWhitespace(metadataJson.charAt(start))) {
            start++;
        }
        int end = start;
        while (end < metadataJson.length() && Character.isDigit(metadataJson.charAt(end))) {
            end++;
        }
        if (end == start) return 0;
        try {
            return Integer.parseInt(metadataJson.substring(start, end));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    public record BudgetEstimate(
            int estimatedPeakMb,
            int budgetLimitMb,
            int estimatedDurationMs,
            String riskTier,
            boolean withinBudget,
            String advice
    ) {
    }
}
