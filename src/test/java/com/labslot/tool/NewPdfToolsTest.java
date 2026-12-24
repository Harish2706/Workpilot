package com.labslot.tool;

import java.awt.Color;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.impl.pdf.CompressPdfTargetTool;
import com.labslot.tool.impl.pdf.DeletePdfPagesTool;
import com.labslot.tool.impl.pdf.NupPdfTool;
import com.labslot.tool.impl.pdf.PdfToExcelTool;
import com.labslot.tool.impl.pdf.PdfToWordTool;
import com.labslot.tool.impl.pdf.ProtectPdfTool;
import com.labslot.tool.impl.pdf.RedactPdfTool;
import com.labslot.tool.impl.pdf.RemovePdfMetadataTool;
import com.labslot.tool.impl.pdf.UnlockPdfTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NewPdfToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void protectAndUnlockPdfWithPassword() throws Exception {
        Path src = createTextPdf(tempDir.resolve("secret.pdf"), List.of("Top secret line"));
        ToolInput in = pdfInput(src);

        ToolResult locked = new ProtectPdfTool().execute(ctx(in, Map.of("password", "myPass123")));
        Path protectedFile = locked.outputs().get(0).path();
        assertThat(locked.summary()).containsEntry("encryption", "AES-256");

        // Wrong password rejected cleanly
        assertThatThrownBy(() -> new UnlockPdfTool().execute(ctx(pdfInput(protectedFile), Map.of("password", "wrong"))))
                .isInstanceOf(BadRequestException.class);

        ToolResult unlocked = new UnlockPdfTool().execute(ctx(pdfInput(protectedFile), Map.of("password", "myPass123")));
        try (PDDocument doc = Loader.loadPDF(unlocked.outputs().get(0).path().toFile())) {
            assertThat(doc.isEncrypted()).isFalse();
            assertThat(new PDFTextStripper().getText(doc)).contains("Top secret line");
        }
    }

    @Test
    void deletePagesAndRemoveBlankAndNupAndMetadata() throws Exception {
        Path src = createTextPdf(tempDir.resolve("pages.pdf"), List.of("Page One", "", "Page Three", "Page Four"));
        ToolResult trimmed = new DeletePdfPagesTool().execute(
                ctx(pdfInput(src), Map.of("pages", "4", "removeBlank", "true")));
        try (PDDocument doc = Loader.loadPDF(trimmed.outputs().get(0).path().toFile())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
            String txt = new PDFTextStripper().getText(doc);
            assertThat(txt).contains("Page One").contains("Page Three").doesNotContain("Page Four");
        }

        ToolResult nup = new NupPdfTool().execute(ctx(pdfInput(src), Map.of("pagesPerSheet", 4)));
        assertThat(nup.summary()).containsEntry("pageCount", 1);

        Path withMeta = tempDir.resolve("meta.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            PDDocumentInformation info = new PDDocumentInformation();
            info.setAuthor("Alice Smith");
            info.setTitle("Confidential Plan");
            doc.setDocumentInformation(info);
            doc.save(withMeta.toFile());
        }
        ToolResult cleaned = new RemovePdfMetadataTool().execute(ctx(pdfInput(withMeta), Map.of()));
        try (PDDocument doc = Loader.loadPDF(cleaned.outputs().get(0).path().toFile())) {
            assertThat(doc.getDocumentInformation().getAuthor()).isNullOrEmpty();
            assertThat(doc.getDocumentInformation().getTitle()).isNullOrEmpty();
        }
    }

    @Test
    void compressTargetPdfToWordPdfToExcelAndRedactFlattensText() throws Exception {
        Path src = createTextPdf(tempDir.resolve("report.pdf"),
                List.of("HEADING:", "Alice  Engineer  9000", "SecretToken12345 on line"));
        ToolInput in = pdfInput(src);

        ToolResult compressed = new CompressPdfTargetTool().execute(ctx(in, Map.of("targetKb", 500)));
        assertThat(compressed.summary()).containsEntry("targetAchieved", true);

        ToolResult docxRes = new PdfToWordTool().execute(ctx(in, Map.of()));
        assertThat(docxRes.outputs().get(0).mimeType()).isEqualTo(FileTypeDetector.MIME_DOCX);
        try (XWPFDocument docx = new XWPFDocument(Files.newInputStream(docxRes.outputs().get(0).path()))) {
            assertThat(docx.getParagraphs()).isNotEmpty();
        }

        ToolResult csvRes = new PdfToExcelTool().execute(ctx(in, Map.of("format", "csv")));
        assertThat(Files.readString(csvRes.outputs().get(0).path())).contains("Alice");

        ToolResult xlsxRes = new PdfToExcelTool().execute(ctx(in, Map.of("format", "xlsx")));
        assertThat(xlsxRes.outputs().get(0).mimeType()).isEqualTo(FileTypeDetector.MIME_XLSX);

        // Redact flattens affected page so secret text cannot be extracted anymore
        ToolResult redacted = new RedactPdfTool().execute(ctx(in, Map.of("terms", "SecretToken12345")));
        assertThat((int) redacted.summary().get("redactionsApplied")).isGreaterThanOrEqualTo(1);
        try (PDDocument doc = Loader.loadPDF(redacted.outputs().get(0).path().toFile())) {
            assertThat(new PDFTextStripper().getText(doc)).doesNotContain("SecretToken12345");
        }
    }

    private ToolInput pdfInput(Path p) throws Exception {
        return new ToolInput(p, p.getFileName().toString(), FileTypeDetector.MIME_PDF, Files.size(p));
    }

    private ToolExecutionContext ctx(ToolInput in, Map<String, Object> params) {
        return new ToolExecutionContext(List.of(in), params, tempDir, null);
    }

    private Path createTextPdf(Path target, List<String> pageTexts) throws Exception {
        try (PDDocument doc = new PDDocument(); OutputStream out = Files.newOutputStream(target)) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (String text : pageTexts) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (!text.isEmpty()) {
                    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                        cs.setNonStrokingColor(Color.BLACK);
                        cs.beginText();
                        cs.setFont(font, 12);
                        cs.newLineAtOffset(50, 700);
                        cs.showText(text);
                        cs.endText();
                    }
                }
            }
            doc.save(out);
        }
        return target;
    }
}
