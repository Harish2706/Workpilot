package com.labslot.workflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Evaluates declarative post-condition assertions attached to DAG nodes so bad outputs
 * trigger fallback routing (e.g. 96 DPI + grayscale retry) or halt cleanly mid-DAG.
 */
@Component
public class QualityGateEvaluator {

    public GateResult evaluate(
            List<WorkflowPlan.AssertionSpec> assertions,
            Path outputPath,
            Map<String, Object> validationDetails
    ) {
        if (assertions == null || assertions.isEmpty()) {
            return new GateResult(true, List.of(), null);
        }
        List<Map<String, Object>> verdicts = new ArrayList<>();
        WorkflowPlan.AssertionSpec firstFailed = null;

        for (WorkflowPlan.AssertionSpec spec : assertions) {
            Double actual = resolveMetric(spec.metric(), outputPath, validationDetails);
            boolean passed = actual != null && compare(actual, spec.op(), spec.target());

            Map<String, Object> verdict = new LinkedHashMap<>();
            verdict.put("metric", spec.metric());
            verdict.put("op", spec.op());
            verdict.put("target", spec.target());
            verdict.put("actual", actual);
            verdict.put("passed", passed);
            verdict.put("description", spec.description() != null ? spec.description()
                    : spec.metric() + " " + spec.op() + " " + formatNum(spec.target()));
            if (spec.fallbackTool() != null && !spec.fallbackTool().isBlank()) {
                verdict.put("fallbackTool", spec.fallbackTool());
            }
            verdicts.add(verdict);

            if (!passed && firstFailed == null) {
                firstFailed = spec;
            }
        }
        return new GateResult(firstFailed == null, verdicts, firstFailed);
    }

    private Double resolveMetric(String metric, Path outputPath, Map<String, Object> details) {
        if (metric == null) {
            return null;
        }
        return switch (metric.trim().toLowerCase(Locale.ROOT)) {
            case "size_bytes" -> {
                if (details != null && details.get("sizeBytes") instanceof Number n) {
                    yield n.doubleValue();
                }
                try {
                    yield outputPath != null && Files.isRegularFile(outputPath)
                            ? (double) Files.size(outputPath)
                            : null;
                } catch (Exception ex) {
                    yield null;
                }
            }
            case "page_count" -> numberFrom(details, "pageCount");
            case "non_empty_text" -> {
                Object textLen = details != null ? details.get("textLength") : null;
                if (textLen instanceof Number n) {
                    yield n.doubleValue() > 0 ? 1.0 : 0.0;
                }
                if (details != null && details.get("charCount") instanceof Number n) {
                    yield n.doubleValue() > 0 ? 1.0 : 0.0;
                }
                try {
                    yield outputPath != null && Files.isRegularFile(outputPath) && Files.size(outputPath) > 0
                            ? 1.0 : 0.0;
                } catch (Exception ex) {
                    yield 0.0;
                }
            }
            case "max_aspect_drift" -> numberFrom(details, "aspectDrift");
            default -> numberFrom(details, metric);
        };
    }

    private Double numberFrom(Map<String, Object> details, String key) {
        if (details == null) {
            return null;
        }
        Object v = details.get(key);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof Boolean b) {
            return b ? 1.0 : 0.0;
        }
        return null;
    }

    private boolean compare(double actual, String op, double target) {
        if (op == null) {
            return false;
        }
        return switch (op.trim()) {
            case "<=" -> actual <= target;
            case "<" -> actual < target;
            case ">=" -> actual >= target;
            case ">" -> actual > target;
            case "==", "=" -> Math.abs(actual - target) < 1e-6;
            case "!=" -> Math.abs(actual - target) >= 1e-6;
            default -> false;
        };
    }

    private String formatNum(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    public record GateResult(
            boolean passed,
            List<Map<String, Object>> verdicts,
            WorkflowPlan.AssertionSpec failedAssertion
    ) {
    }
}
