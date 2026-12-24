package com.labslot.workflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.labslot.file.FileTypeDetector;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class OutputValidator {

    public ValidationReport validate(Path path, String mimeType, Map<String, Object> toolMeta) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (toolMeta != null) {
            details.putAll(toolMeta);
        }
        try {
            long size = Files.size(path);
            details.put("sizeBytes", size);
            if (size == 0 && !FileTypeDetector.MIME_TXT.equals(mimeType)) {
                details.put("reason", "Output file is empty");
                return new ValidationReport(false, details);
            }
            return switch (mimeType) {
                case FileTypeDetector.MIME_PDF -> validatePdf(path, details);
                case FileTypeDetector.MIME_XLSX -> validateXlsx(path, details);
                case FileTypeDetector.MIME_ZIP -> validateZip(path, details);
                default -> {
                    details.put("readable", true);
                    yield new ValidationReport(true, details);
                }
            };
        } catch (Exception ex) {
            details.put("reason", "Output validation failed: " + ex.getMessage());
            return new ValidationReport(false, details);
        }
    }

    private ValidationReport validatePdf(Path path, Map<String, Object> details) throws Exception {
        try (PDDocument doc = Loader.loadPDF(path.toFile())) {
            int pages = doc.getNumberOfPages();
            details.put("verifiedPdf", true);
            details.put("pageCount", pages);
            return new ValidationReport(pages > 0, details);
        }
    }

    private ValidationReport validateXlsx(Path path, Map<String, Object> details) throws Exception {
        try (var in = Files.newInputStream(path);
             Workbook wb = new XSSFWorkbook(in)) {
            int sheets = wb.getNumberOfSheets();
            int rows = 0;
            for (int i = 0; i < sheets; i++) {
                rows += wb.getSheetAt(i).getPhysicalNumberOfRows();
            }
            details.put("verifiedXlsx", true);
            details.put("sheetCount", sheets);
            details.put("verifiedRowCount", rows);
            return new ValidationReport(sheets > 0, details);
        }
    }

    private ValidationReport validateZip(Path path, Map<String, Object> details) throws Exception {
        int entries = 0;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(path))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    entries++;
                }
                zis.closeEntry();
            }
        }
        details.put("verifiedZip", true);
        details.put("verifiedEntryCount", entries);
        return new ValidationReport(entries >= 0, details);
    }

    public record ValidationReport(boolean passed, Map<String, Object> details) {
        public String status() {
            return passed ? "PASSED" : "FAILED";
        }
    }
}
