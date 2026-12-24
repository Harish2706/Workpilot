package com.labslot.file;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.labslot.common.BadRequestException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileTypeDetectorTest {

    private final FileTypeDetector detector = new FileTypeDetector();

    @TempDir
    Path tempDir;

    @Test
    void detectsValidPdfAndCountsPages() throws Exception {
        Path pdf = tempDir.resolve("sample.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(pdf.toFile());
        }
        FileTypeDetector.DetectedFile result = detector.inspect(pdf, "sample.pdf");
        assertThat(result.mimeType()).isEqualTo(FileTypeDetector.MIME_PDF);
        assertThat(result.metadata()).containsEntry("pageCount", 2);
    }

    @Test
    void rejectsSpoofedPdfExtension() throws Exception {
        Path fake = tempDir.resolve("fake.pdf");
        Files.writeString(fake, "definitely not a pdf", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> detector.inspect(fake, "fake.pdf"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("not a valid PDF");
    }

    @Test
    void detectsValidXlsxAndCountsSheets() throws Exception {
        Path xlsx = tempDir.resolve("data.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var sheet = wb.createSheet("Students");
            sheet.createRow(0).createCell(0).setCellValue("id");
            sheet.createRow(1).createCell(0).setCellValue("1");
            wb.write(out);
        }
        FileTypeDetector.DetectedFile result = detector.inspect(xlsx, "data.xlsx");
        assertThat(result.mimeType()).isEqualTo(FileTypeDetector.MIME_XLSX);
        assertThat(result.metadata()).containsEntry("sheetCount", 1);
    }

    @Test
    void detectsValidZipArchive() throws Exception {
        Path zip = tempDir.resolve("pack.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("hello.txt"));
            zos.write("hi".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        FileTypeDetector.DetectedFile result = detector.inspect(zip, "pack.zip");
        assertThat(result.mimeType()).isEqualTo(FileTypeDetector.MIME_ZIP);
        assertThat(result.metadata()).containsEntry("entryCount", 1);
    }

    @Test
    void rejectsUnsupportedExtension() throws Exception {
        Path exe = tempDir.resolve("run.exe");
        Files.writeString(exe, "MZ", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> detector.inspect(exe, "run.exe"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Unsupported file type");
    }
}
