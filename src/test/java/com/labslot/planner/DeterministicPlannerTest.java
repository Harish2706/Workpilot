package com.labslot.planner;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.workflow.WorkflowPlan;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeterministicPlannerTest {

    private final DeterministicPlanner planner = new DeterministicPlanner();

    @Test
    void autoConvertsExcelAndMergesWithPdfPreservingOrder() throws Exception {
        UploadedFile xlsx = file(1L, "report.xlsx", FileTypeDetector.MIME_XLSX, "xlsx");
        UploadedFile pdf = file(2L, "contract.pdf", FileTypeDetector.MIME_PDF, "pdf");

        WorkflowPlan plan = planner.plan("Convert Excel to PDF, then combine both PDFs", List.of(xlsx, pdf));

        assertThat(plan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("spreadsheet_to_pdf", "merge_pdf");
        assertThat(plan.nodes().get(1).inputRefs())
                .containsExactly("step:convert-1.output[0]", "file:2");
    }

    @Test
    void understandsCustomFilenameAndMentionOrderForHarishPrompt() throws Exception {
        // Deliberately pass resolveai.pdf BEFORE budget.xlsx to verify prompt mention ordering!
        UploadedFile resolveAi = file(1L, "resolveai.pdf", FileTypeDetector.MIME_PDF, "pdf");
        UploadedFile excel = file(2L, "budget.xlsx", FileTypeDetector.MIME_XLSX, "xlsx");

        WorkflowPlan plan = planner.plan(
                "convert the excel to pdf and combine it with resolveai ,give it as final pdf with name harish",
                List.of(resolveAi, excel)
        );

        assertThat(plan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("spreadsheet_to_pdf", "merge_pdf");
        assertThat(plan.nodes().get(1).inputRefs())
                .containsExactly("step:convert-1.output[0]", "file:1");
        assertThat(plan.nodes().get(1).params()).containsEntry("outputFileName", "harish.pdf");
    }

    @Test
    void autoConvertsMixedWordImageAndPdfAndCompresses() throws Exception {
        UploadedFile docx = file(10L, "cover.docx", FileTypeDetector.MIME_DOCX, "docx");
        UploadedFile img = file(11L, "chart.png", FileTypeDetector.MIME_PNG, "png");
        UploadedFile pdf = file(12L, "appendix.pdf", FileTypeDetector.MIME_PDF, "pdf");

        WorkflowPlan plan = planner.plan("Merge all into one PDF less than 4 MB", List.of(docx, img, pdf));

        assertThat(plan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("document_to_pdf", "images_to_pdf", "merge_pdf", "compress_pdf_target", "validate_pdf");
        assertThat(plan.nodes().get(2).inputRefs())
                .containsExactly("step:convert-1.output[0]", "step:convert-2.output[0]", "file:12");
        assertThat(plan.nodes().get(4).params()).containsEntry("maxSizeBytes", 4L * 1024 * 1024);
    }

    @Test
    void plansMergeExcelAndDeduplicateWhenPdfNotRequested() throws Exception {
        UploadedFile f1 = file(10L, "s1.xlsx", FileTypeDetector.MIME_XLSX, "xlsx");
        UploadedFile f2 = file(11L, "s2.xlsx", FileTypeDetector.MIME_XLSX, "xlsx");

        WorkflowPlan plan = planner.plan("Merge these Excel files and remove duplicate students", List.of(f1, f2));

        assertThat(plan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("merge_excel", "remove_duplicates");
    }

    @Test
    void plansPdfToImagesAndReorder() throws Exception {
        UploadedFile pdf = file(5L, "slides.pdf", FileTypeDetector.MIME_PDF, "pdf");

        WorkflowPlan toImages = planner.plan("Convert PDF to PNG images", List.of(pdf));
        assertThat(toImages.nodes()).extracting(WorkflowPlan.PlanNode::tool).containsExactly("pdf_to_images");

        WorkflowPlan reorder = planner.plan("Reorder pages 3, 1, 2", List.of(pdf));
        assertThat(reorder.nodes()).extracting(WorkflowPlan.PlanNode::tool).containsExactly("reorder_pdf");
        assertThat(reorder.nodes().get(0).params()).containsEntry("pageOrder", "3,1,2");
    }

    @Test
    void rejectsAudioVideoAndOcrHonestly() throws Exception {
        UploadedFile f1 = file(1L, "doc.pdf", FileTypeDetector.MIME_PDF, "pdf");

        assertThatThrownBy(() -> planner.plan("Transcribe this video to subtitles", List.of(f1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Audio/video");
        assertThatThrownBy(() -> planner.plan("Run OCR on this scanned text", List.of(f1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("OCR");
        assertThatThrownBy(() -> planner.plan("Crack password on this pdf", List.of(f1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("DRM");
    }

    @Test
    void chainsNewToolsForExcelRemoveBlankMergeAndCompressTarget() throws Exception {
        UploadedFile xlsx = file(1L, "data.xlsx", FileTypeDetector.MIME_XLSX, "xlsx");
        UploadedFile resume = file(2L, "resume.pdf", FileTypeDetector.MIME_PDF, "pdf");

        WorkflowPlan plan = planner.plan(
                "Convert Excel to PDF, remove blank pages, merge with resume.pdf, and compress under 1 MB",
                List.of(xlsx, resume)
        );
        assertThat(plan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("spreadsheet_to_pdf", "merge_pdf", "delete_pdf_pages", "compress_pdf_target", "validate_pdf");
        assertThat(plan.nodes().get(3).params()).containsEntry("targetBytes", 1024L * 1024L);

        UploadedFile csv = file(3L, "leads.csv", FileTypeDetector.MIME_CSV, "csv");
        WorkflowPlan csvPlan = planner.plan("Clean this CSV and convert to Excel", List.of(csv));
        assertThat(csvPlan.nodes()).extracting(WorkflowPlan.PlanNode::tool)
                .containsExactly("clean_csv_excel", "csv_to_excel");

        UploadedFile pdf = file(4L, "deck.pdf", FileTypeDetector.MIME_PDF, "pdf");
        assertThat(planner.plan("2 pages per sheet", List.of(pdf)).nodes().get(0).tool()).isEqualTo("nup_pdf");
        assertThat(planner.plan("Convert PDF to Word", List.of(pdf)).nodes().get(0).tool()).isEqualTo("pdf_to_word");
        assertThat(planner.plan("Remove page 2 and 4", List.of(pdf)).nodes().get(0).tool()).isEqualTo("delete_pdf_pages");

        UploadedFile img = file(5L, "sig.png", FileTypeDetector.MIME_PNG, "png");
        assertThat(planner.plan("transparent signature remove background", List.of(img)).nodes().get(0).tool())
                .isEqualTo("remove_white_bg");
        assertThat(planner.plan("circle crop this image", List.of(img)).nodes().get(0).tool())
                .isEqualTo("crop_image");
    }

    private UploadedFile file(Long id, String name, String mime, String ext) throws Exception {
        UploadedFile file = new UploadedFile(
                UUID.randomUUID(), name, mime, ext, 100L, "a".repeat(64),
                UUID.randomUUID() + "/" + UUID.randomUUID(), "{}", Instant.now().plusSeconds(3600), Instant.now()
        );
        Field idField = UploadedFile.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(file, id);
        return file;
    }
}
