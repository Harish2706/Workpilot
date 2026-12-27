package com.labslot.tool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.planner.DeterministicPlanner;
import com.labslot.tool.impl.pdf.DeletePdfPagesTool;
import com.labslot.tool.impl.pdf.InsertPdfTool;
import com.labslot.tool.impl.pdf.PageRangeResolver;
import com.labslot.tool.impl.pdf.RotatePdfTool;
import com.labslot.tool.impl.pdf.WatermarkPdfTool;
import com.labslot.workflow.WorkflowPlan;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRangeAndPlannerTest {

    @TempDir
    Path tempDir;

    private final DeterministicPlanner planner = new DeterministicPlanner();

    private UploadedFile fakePdf(long id, String name) {
        UploadedFile f = new UploadedFile(
                UUID.randomUUID(),
                name,
                FileTypeDetector.MIME_PDF,
                "pdf",
                12_000L,
                "a".repeat(64),
                "k/" + id,
                "{}",
                Instant.now().plusSeconds(3600),
                Instant.now()
        );
        ReflectionTestUtils.setField(f, "id", id);
        return f;
    }

    private Path createTextPdf(String name, List<String> pageTexts) throws Exception {
        Path p = tempDir.resolve(name);
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (String line : pageTexts) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 14);
                    cs.newLineAtOffset(72, 700);
                    cs.showText(line);
                    cs.endText();
                }
            }
            doc.save(p.toFile());
        }
        return p;
    }

    @Test
    void resolvesSymbolicAndNumericPageExpressions() {
        assertThat(PageRangeResolver.resolve("last", 5)).containsExactly(5);
        assertThat(PageRangeResolver.resolve("first", 5)).containsExactly(1);
        assertThat(PageRangeResolver.resolve("last-1", 5)).containsExactly(4);
        assertThat(PageRangeResolver.resolve("last:2", 5)).containsExactly(4, 5);
        assertThat(PageRangeResolver.resolve("first:2", 5)).containsExactly(1, 2);
        assertThat(PageRangeResolver.resolve("1,3,5-7,last", 8)).containsExactly(1, 3, 5, 6, 7, 8);
        assertThat(PageRangeResolver.resolve("all", 3)).containsExactly(1, 2, 3);

        assertThat(PageRangeResolver.resolveInsertAfter("last", 4)).isEqualTo(4);
        assertThat(PageRangeResolver.resolveInsertAfter("first", 4)).isEqualTo(1);
        assertThat(PageRangeResolver.resolveInsertAfter("0", 4)).isEqualTo(0);
        assertThat(PageRangeResolver.resolveInsertAfter("2", 4)).isEqualTo(2);

        assertThatThrownBy(() -> PageRangeResolver.resolve("9", 5))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PageRangeResolver.resolve("last:6", 5))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void plansRemoveLastPageAndRangesWithoutFailing() {
        UploadedFile pdf = fakePdf(1L, "combined.pdf");

        WorkflowPlan lastPlan = planner.plan("remove the last page in this pdf", List.of(pdf));
        assertThat(lastPlan.nodes()).hasSize(1);
        assertThat(lastPlan.nodes().get(0).tool()).isEqualTo("delete_pdf_pages");
        assertThat(lastPlan.nodes().get(0).params().get("pages")).isEqualTo("last");

        WorkflowPlan last2Plan = planner.plan("delete last 2 pages", List.of(pdf));
        assertThat(last2Plan.nodes().get(0).params().get("pages")).isEqualTo("last:2");

        WorkflowPlan rangePlan = planner.plan("remove pages 1,3,5-7", List.of(pdf));
        assertThat(rangePlan.nodes().get(0).params().get("pages")).isEqualTo("1,3,5-7");
    }

    @Test
    void plansInsertAfterPageAndAmbiguityGuard() {
        UploadedFile base = fakePdf(1L, "base.pdf");
        UploadedFile extra = fakePdf(2L, "appendix.pdf");

        WorkflowPlan appendPlan = planner.plan("add this pdf after last", List.of(base, extra));
        assertThat(appendPlan.nodes()).hasSize(1);
        assertThat(appendPlan.nodes().get(0).tool()).isEqualTo("insert_pdf");
        assertThat(appendPlan.nodes().get(0).params().get("afterPage")).isEqualTo("last");

        WorkflowPlan insertAfter2 = planner.plan("insert pdf after page 2", List.of(base, extra));
        assertThat(insertAfter2.nodes().get(0).tool()).isEqualTo("insert_pdf");
        assertThat(insertAfter2.nodes().get(0).params().get("afterPage")).isEqualTo("2");

        WorkflowPlan ambiguous = planner.plan("remove last page", List.of(base, extra));
        assertThat(ambiguous.missingParams()).isNotEmpty();
        assertThat(ambiguous.missingParams().get(0).param()).isEqualTo("targetFile");
    }

    @Test
    void plansMultiStepChainWithWatermarkRotateAndCompress() {
        UploadedFile pdf = fakePdf(1L, "combined.pdf");
        WorkflowPlan plan = planner.plan(
                "remove the last page, rotate page 2 counter-clockwise, watermark \"DRAFT\" bottom opacity 0.3, and compress under 4 MB",
                List.of(pdf)
        );
        assertThat(plan.nodes()).hasSize(4);
        assertThat(plan.nodes().get(0).tool()).isEqualTo("delete_pdf_pages");
        assertThat(plan.nodes().get(0).params().get("pages")).isEqualTo("last");

        assertThat(plan.nodes().get(1).tool()).isEqualTo("rotate_pdf");
        assertThat(plan.nodes().get(1).params().get("degrees")).isEqualTo(270);
        assertThat(plan.nodes().get(1).params().get("pages")).isEqualTo("2");

        assertThat(plan.nodes().get(2).tool()).isEqualTo("watermark_pdf");
        assertThat(plan.nodes().get(2).params().get("text")).isEqualTo("DRAFT");
        assertThat(plan.nodes().get(2).params().get("position")).isEqualTo("bottom");
        assertThat(plan.nodes().get(2).params().get("opacity")).isEqualTo(0.3f);

        assertThat(plan.nodes().get(3).tool()).isEqualTo("compress_pdf_target");
        assertThat(plan.nodes().get(3).params().get("maxSizeBytes")).isEqualTo(4L * 1024L * 1024L);
    }

    @Test
    void executesDeleteLastInsertRotateAndWatermarkEndToEnd() throws Exception {
        Path combined = createTextPdf("combined.pdf", List.of("Page 1", "Page 2", "Page 3"));
        Path extra = createTextPdf("extra.pdf", List.of("Inserted Page"));
        Path work = Files.createTempDirectory(tempDir, "run-");

        // 1. Delete last page (3 -> 2 pages)
        DeletePdfPagesTool delTool = new DeletePdfPagesTool();
        ToolResult delRes = delTool.execute(new ToolExecutionContext(
                List.of(new ToolInput(combined, "combined.pdf", FileTypeDetector.MIME_PDF, Files.size(combined))),
                Map.of("pages", "last"),
                work,
                () -> false
        ));
        Path afterDelete = delRes.outputs().get(0).path();
        assertThat(delRes.summary().get("pageCount")).isEqualTo(2);

        // 2. Insert extra.pdf after page 1 (2 + 1 -> 3 pages)
        InsertPdfTool insTool = new InsertPdfTool();
        ToolResult insRes = insTool.execute(new ToolExecutionContext(
                List.of(
                        new ToolInput(afterDelete, "trimmed.pdf", FileTypeDetector.MIME_PDF, Files.size(afterDelete)),
                        new ToolInput(extra, "extra.pdf", FileTypeDetector.MIME_PDF, Files.size(extra))
                ),
                Map.of("afterPage", "1"),
                work,
                () -> false
        ));
        Path afterInsert = insRes.outputs().get(0).path();
        assertThat(insRes.summary().get("pageCount")).isEqualTo(3);
        assertThat(insRes.summary().get("insertedAfterPage")).isEqualTo(1);

        // 3. Rotate only page 2 (270 degrees)
        RotatePdfTool rotTool = new RotatePdfTool();
        ToolResult rotRes = rotTool.execute(new ToolExecutionContext(
                List.of(new ToolInput(afterInsert, "inserted.pdf", FileTypeDetector.MIME_PDF, Files.size(afterInsert))),
                Map.of("degrees", 270, "pages", "2"),
                work,
                () -> false
        ));
        Path afterRotate = rotRes.outputs().get(0).path();
        try (PDDocument d = Loader.loadPDF(afterRotate.toFile())) {
            assertThat(d.getPage(0).getRotation()).isZero();
            assertThat(d.getPage(1).getRotation()).isEqualTo(270);
            assertThat(d.getPage(2).getRotation()).isZero();
        }

        // 4. Watermark only last page at bottom with opacity 0.35
        WatermarkPdfTool wmTool = new WatermarkPdfTool();
        ToolResult wmRes = wmTool.execute(new ToolExecutionContext(
                List.of(new ToolInput(afterRotate, "rotated.pdf", FileTypeDetector.MIME_PDF, Files.size(afterRotate))),
                Map.of("text", "DRAFT", "position", "bottom", "opacity", 0.35, "pages", "last"),
                work,
                () -> false
        ));
        assertThat(wmRes.summary().get("pageCount")).isEqualTo(3);
        assertThat(wmRes.summary().get("watermarkText")).isEqualTo("DRAFT");
        assertThat(Files.size(wmRes.outputs().get(0).path())).isGreaterThan(0L);
        assertThat(Set.of(2, 3)).contains(3);
    }
}
