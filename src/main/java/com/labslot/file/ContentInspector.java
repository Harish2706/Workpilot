package com.labslot.file;

import java.io.BufferedReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

/**
 * Semantic content inspection beyond magic-byte detection.
 * Bounds checks strictly (first 3 PDF pages / first 25 sheet rows) to stay fast on 512 MB RAM.
 */
@Component
public class ContentInspector {

    private static final int MAX_PDF_SAMPLE_PAGES = 3;
    private static final int MAX_SHEET_SAMPLE_ROWS = 25;

    public FileInsight inspectFile(Path path, UploadedFile file) {
        String mime = file.getDetectedMime();
        Map<String, Object> signals = new LinkedHashMap<>();
        List<String> advisories = new ArrayList<>();

        try {
            if (FileTypeDetector.MIME_PDF.equals(mime)) {
                inspectPdf(path, file.getOriginalName(), signals, advisories);
            } else if (FileTypeDetector.MIME_CSV.equals(mime) || FileTypeDetector.MIME_TSV.equals(mime)) {
                char delim = FileTypeDetector.MIME_TSV.equals(mime) ? '\t' : ',';
                inspectDelimited(path, file.getOriginalName(), delim, signals, advisories);
            } else if (FileTypeDetector.MIME_XLSX.equals(mime) || FileTypeDetector.MIME_XLS.equals(mime)) {
                inspectWorkbook(path, file.getOriginalName(), signals, advisories);
            }
        } catch (Exception ex) {
            signals.put("inspectionWarning", "Partial content scan skipped");
        }
        return new FileInsight(file.getId(), file.getOriginalName(), file.getFileExtension(), signals, advisories);
    }

    public List<String> crossFileAdvisories(List<FileInsight> insights) {
        List<String> warnings = new ArrayList<>();
        // Check diverging spreadsheet schemas across CSV/Excel uploads
        List<FileInsight> sheets = insights.stream()
                .filter(i -> i.signals().containsKey("headers"))
                .toList();
        if (sheets.size() >= 2) {
            @SuppressWarnings("unchecked")
            List<String> base = (List<String>) sheets.get(0).signals().get("headers");
            Set<String> baseSet = new LinkedHashSet<>(base);
            for (int i = 1; i < sheets.size(); i++) {
                @SuppressWarnings("unchecked")
                List<String> other = (List<String>) sheets.get(i).signals().get("headers");
                Set<String> otherSet = new LinkedHashSet<>(other);
                if (!baseSet.equals(otherSet)) {
                    warnings.add("Spreadsheet schemas differ between '" + sheets.get(0).fileName()
                            + "' (" + baseSet.size() + " cols) and '" + sheets.get(i).fileName()
                            + "' (" + otherSet.size() + " cols). Merging may introduce blank columns.");
                    break;
                }
            }
        }
        return warnings;
    }

    private void inspectPdf(Path path, String name, Map<String, Object> signals, List<String> advisories) throws Exception {
        try (PDDocument doc = Loader.loadPDF(path.toFile())) {
            int pages = doc.getNumberOfPages();
            signals.put("pageCount", pages);
            int portrait = 0;
            int landscape = 0;
            for (int i = 0; i < pages; i++) {
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getMediaBox();
                int rot = page.getRotation() % 180;
                float w = rot == 0 ? box.getWidth() : box.getHeight();
                float h = rot == 0 ? box.getHeight() : box.getWidth();
                if (w > h + 2) landscape++;
                else portrait++;
            }
            boolean mixed = portrait > 0 && landscape > 0;
            signals.put("portraitPages", portrait);
            signals.put("landscapePages", landscape);
            signals.put("mixedOrientation", mixed);
            if (mixed) {
                advisories.add("'" + name + "' mixes portrait (" + portrait + ") and landscape ("
                        + landscape + ") pages. Rotate pages before merging for uniform layout.");
            }

            PDFTextStripper stripper = new PDFTextStripper();
            int sampleEnd = Math.min(pages, MAX_PDF_SAMPLE_PAGES);
            stripper.setStartPage(1);
            stripper.setEndPage(sampleEnd);
            String sampleText = stripper.getText(doc);
            int textChars = sampleText == null ? 0 : sampleText.replaceAll("\\s+", "").length();
            boolean likelyScanned = pages > 0 && textChars < 20;
            signals.put("sampleTextChars", textChars);
            signals.put("isScannedLikely", likelyScanned);
            if (likelyScanned) {
                advisories.add("'" + name + "' appears to be scanned/image-only. Run OCR (in Tools) before extracting text.");
            }
        }
    }

    private void inspectDelimited(Path path, String name, char delim, Map<String, Object> signals, List<String> advisories)
            throws Exception {
        List<String> headers = new ArrayList<>();
        int raggedRows = 0;
        int duplicateHeaders = 0;
        int rowsRead = 0;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null && rowsRead <= MAX_SHEET_SAMPLE_ROWS) {
                if (line.isBlank()) continue;
                String[] parts = line.split(java.util.regex.Pattern.quote(String.valueOf(delim)), -1);
                if (rowsRead == 0) {
                    Set<String> seen = new LinkedHashSet<>();
                    for (String p : parts) {
                        String h = p.trim();
                        headers.add(h);
                        if (!seen.add(h.toLowerCase())) duplicateHeaders++;
                    }
                } else if (parts.length != headers.size()) {
                    raggedRows++;
                }
                rowsRead++;
            }
        }
        signals.put("headers", headers);
        signals.put("columnCount", headers.size());
        signals.put("raggedRowCount", raggedRows);
        signals.put("duplicateHeaderCount", duplicateHeaders);
        if (raggedRows > 0) {
            advisories.add("'" + name + "' has " + raggedRows + " ragged row(s) with mismatched column counts.");
        }
        if (duplicateHeaders > 0) {
            advisories.add("'" + name + "' has " + duplicateHeaders + " duplicate header name(s).");
        }
    }

    private void inspectWorkbook(Path path, String name, Map<String, Object> signals, List<String> advisories)
            throws Exception {
        try (InputStream in = Files.newInputStream(path);
             Workbook wb = WorkbookFactory.create(in)) {
            if (wb.getNumberOfSheets() == 0) return;
            Sheet sheet = wb.getSheetAt(0);
            Row headerRow = sheet.getRow(sheet.getFirstRowNum());
            if (headerRow == null) return;
            List<String> headers = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            int duplicateHeaders = 0;
            for (int c = 0; c < headerRow.getLastCellNum(); c++) {
                Cell cell = headerRow.getCell(c);
                String h = cell == null ? "" : cell.toString().trim();
                headers.add(h);
                if (!h.isEmpty() && !seen.add(h.toLowerCase())) duplicateHeaders++;
            }
            signals.put("headers", headers);
            signals.put("columnCount", headers.size());
            signals.put("sheetCount", wb.getNumberOfSheets());
            signals.put("duplicateHeaderCount", duplicateHeaders);
            if (duplicateHeaders > 0) {
                advisories.add("'" + name + "' has " + duplicateHeaders + " duplicate column header(s) on sheet 1.");
            }
        }
    }

    public record FileInsight(
            Long fileId,
            String fileName,
            String extension,
            Map<String, Object> signals,
            List<String> advisories
    ) {
    }
}
