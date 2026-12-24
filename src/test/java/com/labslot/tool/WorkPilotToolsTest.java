package com.labslot.tool;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.impl.archive.CreateZipTool;
import com.labslot.tool.impl.archive.ExtractZipTool;
import com.labslot.tool.impl.archive.ListArchiveContentsTool;
import com.labslot.tool.impl.pdf.ExtractPdfTextTool;
import com.labslot.tool.impl.pdf.MergePdfTool;
import com.labslot.tool.impl.pdf.RotatePdfTool;
import com.labslot.tool.impl.pdf.SplitPdfTool;
import com.labslot.tool.impl.pdf.ValidatePdfTool;
import com.labslot.tool.impl.spreadsheet.CsvToExcelTool;
import com.labslot.tool.impl.spreadsheet.ExcelToCsvTool;
import com.labslot.tool.impl.spreadsheet.MergeExcelTool;
import com.labslot.tool.impl.spreadsheet.RemoveDuplicatesTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkPilotToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void mergeSplitRotateExtractAndValidatePdf() throws Exception {
        Path p1 = createPdf(tempDir.resolve("a.pdf"), "Hello Alpha", 1);
        Path p2 = createPdf(tempDir.resolve("b.pdf"), "Hello Beta", 2);

        ToolResult merged = new MergePdfTool().execute(new ToolExecutionContext(
                List.of(
                        new ToolInput(p1, "a.pdf", FileTypeDetector.MIME_PDF, Files.size(p1)),
                        new ToolInput(p2, "b.pdf", FileTypeDetector.MIME_PDF, Files.size(p2))
                ),
                Map.of("outputFileName", "combined.pdf"),
                tempDir,
                null
        ));
        Path combined = merged.outputs().get(0).path();
        assertThat(merged.summary()).containsEntry("pageCount", 3);

        ToolResult splitRange = new SplitPdfTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(combined, "combined.pdf", FileTypeDetector.MIME_PDF, Files.size(combined))),
                Map.of("pageRange", "2-3"),
                tempDir,
                null
        ));
        assertThat(splitRange.summary()).containsEntry("pageCount", 2);

        ToolResult rotated = new RotatePdfTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(combined, "combined.pdf", FileTypeDetector.MIME_PDF, Files.size(combined))),
                Map.of("degrees", 90),
                tempDir,
                null
        ));
        try (PDDocument doc = Loader.loadPDF(rotated.outputs().get(0).path().toFile())) {
            assertThat(doc.getPage(0).getRotation()).isEqualTo(90);
        }

        ToolResult extracted = new ExtractPdfTextTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(combined, "combined.pdf", FileTypeDetector.MIME_PDF, Files.size(combined))),
                Map.of(),
                tempDir,
                null
        ));
        String text = Files.readString(extracted.outputs().get(0).path(), StandardCharsets.UTF_8);
        assertThat(text).contains("Hello Alpha").contains("Hello Beta");

        ToolResult validateFail = new ValidatePdfTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(combined, "combined.pdf", FileTypeDetector.MIME_PDF, Files.size(combined))),
                Map.of("maxSizeBytes", 10L),
                tempDir,
                null
        ));
        assertThat(validateFail.summary()).containsEntry("valid", false);
        assertThat(validateFail.warnings()).isNotEmpty();
    }

    @Test
    void csvExcelMergeAndDeduplicateRoundtrip() throws Exception {
        Path csv1 = tempDir.resolve("students1.csv");
        Files.writeString(csv1, "id,name\n1,Alice\n2,Bob\n", StandardCharsets.UTF_8);
        Path csv2 = tempDir.resolve("students2.csv");
        Files.writeString(csv2, "id,name\n2,Bob\n3,Carol\n", StandardCharsets.UTF_8);

        CsvToExcelTool csvToExcel = new CsvToExcelTool();
        Path x1 = csvToExcel.execute(new ToolExecutionContext(
                List.of(new ToolInput(csv1, "students1.csv", FileTypeDetector.MIME_CSV, Files.size(csv1))),
                Map.of(),
                tempDir,
                null
        )).outputs().get(0).path();
        Path x2 = csvToExcel.execute(new ToolExecutionContext(
                List.of(new ToolInput(csv2, "students2.csv", FileTypeDetector.MIME_CSV, Files.size(csv2))),
                Map.of(),
                tempDir,
                null
        )).outputs().get(0).path();

        ToolResult merged = new MergeExcelTool().execute(new ToolExecutionContext(
                List.of(
                        new ToolInput(x1, "s1.xlsx", FileTypeDetector.MIME_XLSX, Files.size(x1)),
                        new ToolInput(x2, "s2.xlsx", FileTypeDetector.MIME_XLSX, Files.size(x2))
                ),
                Map.of(),
                tempDir,
                null
        ));
        assertThat(merged.summary()).containsEntry("mode", "COMBINED_ROWS");
        assertThat(merged.summary()).containsEntry("rowCount", 4);

        ToolResult deduped = new RemoveDuplicatesTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(merged.outputs().get(0).path(), "merged.xlsx", FileTypeDetector.MIME_XLSX, 100)),
                Map.of("keyColumns", "id"),
                tempDir,
                null
        ));
        assertThat(deduped.summary()).containsEntry("uniqueRowCount", 3);
        assertThat(deduped.summary()).containsEntry("removedDuplicates", 1);

        try (Workbook wb = new XSSFWorkbook(Files.newInputStream(deduped.outputs().get(0).path()))) {
            assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(4); // header + 3 unique
        }

        ToolResult backToCsv = new ExcelToCsvTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(deduped.outputs().get(0).path(), "deduped.xlsx", FileTypeDetector.MIME_XLSX, 100)),
                Map.of(),
                tempDir,
                null
        ));
        assertThat(Files.readString(backToCsv.outputs().get(0).path(), StandardCharsets.UTF_8))
                .contains("Alice")
                .contains("Bob")
                .contains("Carol");
    }

    @Test
    void createListAndSafelyExtractZipBlockingZipSlip() throws Exception {
        Path f1 = tempDir.resolve("notes.txt");
        Files.writeString(f1, "WorkPilot notes", StandardCharsets.UTF_8);

        ToolResult zipped = new CreateZipTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(f1, "notes.txt", FileTypeDetector.MIME_TXT, Files.size(f1))),
                Map.of("outputFileName", "bundle.zip"),
                tempDir,
                null
        ));
        Path zipPath = zipped.outputs().get(0).path();

        ToolResult manifest = new ListArchiveContentsTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(zipPath, "bundle.zip", FileTypeDetector.MIME_ZIP, Files.size(zipPath))),
                Map.of(),
                tempDir,
                null
        ));
        assertThat(Files.readString(manifest.outputs().get(0).path(), StandardCharsets.UTF_8))
                .contains("notes.txt");

        ToolResult extracted = new ExtractZipTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(zipPath, "bundle.zip", FileTypeDetector.MIME_ZIP, Files.size(zipPath))),
                Map.of(),
                tempDir,
                null
        ));
        assertThat(extracted.outputs()).hasSize(2);
        assertThat(extracted.outputs()).extracting(o -> o.fileName())
                .containsExactlyInAnyOrder("notes.txt", "manifest.json");
        assertThat(Files.readString(extracted.outputs().get(0).path(), StandardCharsets.UTF_8))
                .isEqualTo("WorkPilot notes");

        // Zip-Slip attack attempt
        Path evilZip = tempDir.resolve("evil.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(evilZip));
             OutputStream ignored = OutputStream.nullOutputStream()) {
            zos.putNextEntry(new ZipEntry("../../outside.txt"));
            zos.write("pwn".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        assertThatThrownBy(() -> new ExtractZipTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(evilZip, "evil.zip", FileTypeDetector.MIME_ZIP, Files.size(evilZip))),
                Map.of(),
                tempDir,
                null
        )))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("unsafe entry path");
    }

    private Path createPdf(Path target, String text, int pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText(text + " page " + (i + 1));
                    cs.endText();
                }
            }
            doc.save(target.toFile());
        }
        return target;
    }
}
