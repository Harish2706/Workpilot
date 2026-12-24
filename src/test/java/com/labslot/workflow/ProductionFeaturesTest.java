package com.labslot.workflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.common.PiiTripwireScanner;
import com.labslot.file.ContentInspector;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.planner.PlanRationaleBuilder;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.impl.archive.CreateZipTool;
import com.labslot.tool.impl.pdf.CompressPdfTargetTool;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ProductionFeaturesTest {

    @TempDir
    Path tempDir;

    @Test
    void qualityGateEvaluatesMetricsAndSignalsFallback() throws Exception {
        Path file = tempDir.resolve("big.pdf");
        Files.write(file, new byte[2000]);

        QualityGateEvaluator evaluator = new QualityGateEvaluator();
        WorkflowPlan.AssertionSpec sizeGate = new WorkflowPlan.AssertionSpec(
                "size_bytes", "<=", 1000, "compress_pdf_target",
                Map.of("targetKb", 10, "dpi", 96, "grayscale", true),
                "Size <= 1000 bytes"
        );
        var missed = evaluator.evaluate(List.of(sizeGate), file, Map.of("sizeBytes", 2000L));
        assertThat(missed.passed()).isFalse();
        assertThat(missed.failedAssertion().fallbackTool()).isEqualTo("compress_pdf_target");
        assertThat(missed.failedAssertion().fallbackParams()).containsEntry("grayscale", true);

        var passed = evaluator.evaluate(List.of(
                new WorkflowPlan.AssertionSpec("page_count", ">=", 1, null, null, "At least 1 page"),
                new WorkflowPlan.AssertionSpec("non_empty_text", "==", 1, null, null, "Has text")
        ), file, Map.of("pageCount", 3, "textLength", 120));
        assertThat(passed.passed()).isTrue();
    }

    @Test
    void planRationaleBuilderEnrichesAssertionsAndSlotMetadata() {
        PlanRationaleBuilder builder = new PlanRationaleBuilder();
        WorkflowPlan raw = new WorkflowPlan(
                "1.0",
                "Compress & Merge",
                "DETERMINISTIC",
                false,
                List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("conv-1", "spreadsheet_to_pdf", "Convert Excel", List.of(), List.of("file:1"), Map.of(), null, 60, "FAIL_WORKFLOW"),
                        new WorkflowPlan.PlanNode("merge-1", "merge_pdf", "Merge PDFs", List.of("conv-1"), List.of("step:conv-1.output[0]", "file:2"), Map.of("outputFileName", "final.pdf"), null, 60, "FAIL_WORKFLOW"),
                        new WorkflowPlan.PlanNode("comp-1", "compress_pdf_target", "Compress under 500 KB", List.of("merge-1"), List.of("step:merge-1.output[0]"), Map.of("targetKb", 500), null, 60, "FAIL_WORKFLOW")
                ),
                List.of("step:comp-1.output[0]")
        );
        UploadedFile f1 = mockFile("report.xlsx", FileTypeDetector.MIME_XLSX, "xlsx", 1024, "{}");
        UploadedFile f2 = mockFile("contract.pdf", FileTypeDetector.MIME_PDF, "pdf", 2048, "{\"pageCount\":2}");

        WorkflowPlan enriched = builder.enrich(raw, List.of(f1, f2), "merge and compress under 500kb");
        assertThat(enriched.rationale()).hasSize(3);
        assertThat(enriched.rationale().get(0).reason()).contains("merge_pdf");
        assertThat(enriched.slots()).anyMatch(s -> "targetKb".equals(s.name()) && "explicit".equals(s.status()));
        assertThat(enriched.slots()).anyMatch(s -> "outputFileName".equals(s.name()) && "final.pdf".equals(s.value()));
        assertThat(enriched.nodes().get(2).assertions()).hasSize(1);
        assertThat(enriched.nodes().get(2).assertions().get(0).fallbackParams()).containsEntry("dpi", 96);
    }

    @Test
    void contentInspectorDetectsScannedMixedOrientationAndSchemaDivergence() throws Exception {
        ContentInspector inspector = new ContentInspector();

        Path mixedPdf = tempDir.resolve("mixed.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(PDRectangle.A4)); // portrait
            doc.addPage(new PDPage(new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()))); // landscape
            doc.save(mixedPdf.toFile());
        }
        var pdfInsight = inspector.inspectFile(mixedPdf, mockFile("mixed.pdf", FileTypeDetector.MIME_PDF, "pdf", Files.size(mixedPdf), "{}"));
        assertThat(pdfInsight.signals()).containsEntry("mixedOrientation", true);
        assertThat(pdfInsight.signals()).containsEntry("isScannedLikely", true);
        assertThat(pdfInsight.advisories()).hasSize(2);

        Path csv1 = tempDir.resolve("a.csv");
        Files.writeString(csv1, "id,name,email\n1,Alice,a@b.com\n2,Bob\n");
        Path csv2 = tempDir.resolve("b.csv");
        Files.writeString(csv2, "id,full_name\n3,Carol\n");

        var i1 = inspector.inspectFile(csv1, mockFile("a.csv", FileTypeDetector.MIME_CSV, "csv", Files.size(csv1), "{}"));
        var i2 = inspector.inspectFile(csv2, mockFile("b.csv", FileTypeDetector.MIME_CSV, "csv", Files.size(csv2), "{}"));
        assertThat(i1.signals()).containsEntry("raggedRowCount", 1);
        assertThat(inspector.crossFileAdvisories(List.of(i1, i2))).hasSize(1);
    }

    @Test
    void resourceBudgetEstimatorFlagsOverBudgetPlans() {
        ResourceBudgetEstimator estimator = new ResourceBudgetEstimator(180);
        UploadedFile hugePdf = mockFile("huge.pdf", FileTypeDetector.MIME_PDF, "pdf", 25 * 1024 * 1024L, "{\"pageCount\":200}");
        WorkflowPlan heavyPlan = new WorkflowPlan(
                "1.0", "Heavy", "DETERMINISTIC", false, List.of(),
                List.of(new WorkflowPlan.PlanNode("c1", "compress_pdf_target", "Compress", List.of(), List.of("file:1"), Map.of(), null, 60, "FAIL_WORKFLOW")),
                List.of("step:c1.output[0]")
        );
        var estimate = estimator.estimate(heavyPlan, List.of(hugePdf));
        assertThat(estimate.withinBudget()).isFalse();
        assertThat(estimate.riskTier()).isEqualTo("HIGH");
    }

    @Test
    void piiTripwireScannerFlagsSecretsAndContactInfo() {
        PiiTripwireScanner scanner = new PiiTripwireScanner();
        List<String> warnings = scanner.scanText("Contact alice@example.com or call +91 98765 43210 key sk-1234567890abcdefghijklmn");
        assertThat(warnings).hasSizeGreaterThanOrEqualTo(3);
        assertThat(scanner.scanFilename("passport_scan.pdf")).isNotEmpty();
        assertThat(scanner.scanText("Meeting agenda: review quarterly roadmap.")).isEmpty();
    }

    @Test
    void createZipEmbedsProvenanceManifestAndStepMemoKeysAreDeterministic() throws Exception {
        Path doc = tempDir.resolve("notes.txt");
        Files.writeString(doc, "hello workpilot");

        CreateZipTool zipTool = new CreateZipTool();
        ToolExecutionContext ctx = new ToolExecutionContext(
                List.of(new ToolInput(doc, "notes.txt", FileTypeDetector.MIME_TXT, Files.size(doc))),
                Map.of("outputFileName", "bundle.zip"),
                tempDir,
                () -> false
        );
        var result = zipTool.execute(ctx);
        Path zipPath = result.outputs().get(0).path();
        boolean foundManifest = false;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipPath))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("manifest.json".equals(entry.getName())) {
                    String json = new String(zis.readAllBytes());
                    assertThat(json).contains("workpilot-provenance/1.0");
                    assertThat(json).contains("notes.txt");
                    assertThat(json).contains("sha256");
                    foundManifest = true;
                }
            }
        }
        assertThat(foundManifest).isTrue();

        StepMemoService memo = new StepMemoService(mock(StepMemoCacheRepository.class), null, new ObjectMapper(), 120);
        ToolInput in = new ToolInput(doc, "notes.txt", FileTypeDetector.MIME_TXT, Files.size(doc));
        String k1 = memo.computeKey("merge_pdf", "1.0", Map.of("b", 2, "a", 1), List.of(in));
        String k2 = memo.computeKey("merge_pdf", "1.0", Map.of("a", 1, "b", 2), List.of(in));
        assertThat(k1).isEqualTo(k2);
        assertThat(memo.isCacheable("protect_pdf", Map.of("password", "secret"))).isFalse();
        assertThat(memo.isCacheable("merge_pdf", Map.of())).isTrue();
    }

    @Test
    void compressPdfTargetSupportsGrayscaleDpiFallbackMode() throws Exception {
        Path pdf = tempDir.resolve("sample.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(pdf.toFile());
        }
        CompressPdfTargetTool tool = new CompressPdfTargetTool();
        ToolExecutionContext ctx = new ToolExecutionContext(
                List.of(new ToolInput(pdf, "sample.pdf", FileTypeDetector.MIME_PDF, Files.size(pdf))),
                Map.of("targetKb", 50, "dpi", 96, "grayscale", true, "outputFileName", "small.pdf"),
                tempDir,
                () -> false
        );
        var res = tool.execute(ctx);
        assertThat(res.outputs()).hasSize(1);
        assertThat(res.summary()).containsEntry("grayscale", true);
    }

    private UploadedFile mockFile(String name, String mime, String ext, long size, String metaJson) {
        return new UploadedFile(
                UUID.randomUUID(), name, mime, ext, size,
                "a".repeat(64), "key/" + name, metaJson,
                Instant.now().plusSeconds(3600), Instant.now()
        );
    }
}
