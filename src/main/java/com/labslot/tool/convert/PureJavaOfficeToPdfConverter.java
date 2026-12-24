package com.labslot.tool.convert;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.hslf.usermodel.HSLFPictureShape;
import org.apache.poi.hslf.usermodel.HSLFShape;
import org.apache.poi.hslf.usermodel.HSLFSlide;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hslf.usermodel.HSLFTextShape;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

@Component
public class PureJavaOfficeToPdfConverter implements OfficeToPdfConverter {

    private static final float MARGIN = 40f;
    private static final PDType1Font FONT_REGULAR = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDType1Font FONT_BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    @Override
    public String engineName() {
        return "pure-java";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void convert(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        String mime = input.mimeType();
        if (FileTypeDetector.MIME_XLSX.equals(mime) || FileTypeDetector.MIME_XLS.equals(mime)) {
            convertWorkbook(input, outputPdf, FileTypeDetector.MIME_XLSX.equals(mime), context);
        } else if (FileTypeDetector.MIME_CSV.equals(mime) || FileTypeDetector.MIME_TSV.equals(mime)) {
            convertCsv(input, outputPdf, FileTypeDetector.MIME_TSV.equals(mime), context);
        } else if (FileTypeDetector.MIME_DOCX.equals(mime)) {
            convertDocx(input, outputPdf, context);
        } else if (FileTypeDetector.MIME_DOC.equals(mime)) {
            convertDoc(input, outputPdf, context);
        } else if (FileTypeDetector.MIME_PPTX.equals(mime)) {
            convertPptx(input, outputPdf, context);
        } else if (FileTypeDetector.MIME_PPT.equals(mime)) {
            convertPpt(input, outputPdf, context);
        } else {
            convertPlainText(input, outputPdf, context);
        }
    }

    private void convertWorkbook(ToolInput input, Path outputPdf, boolean xlsx, ToolExecutionContext context) throws Exception {
        DataFormatter formatter = new DataFormatter();
        try (InputStream in = Files.newInputStream(input.path());
             Workbook wb = xlsx ? new XSSFWorkbook(in) : new HSSFWorkbook(in);
             PDDocument pdf = new PDDocument()) {
            for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                context.checkCancelled();
                Sheet sheet = wb.getSheetAt(s);
                List<List<String>> rows = new ArrayList<>();
                int maxCols = 0;
                for (Row row : sheet) {
                    int lastCol = Math.max(0, row.getLastCellNum());
                    if (lastCol == 0) {
                        continue;
                    }
                    List<String> vals = new ArrayList<>(lastCol);
                    for (int c = 0; c < lastCol; c++) {
                        vals.add(formatter.formatCellValue(row.getCell(c)));
                    }
                    rows.add(vals);
                    maxCols = Math.max(maxCols, lastCol);
                }
                if (rows.isEmpty()) {
                    renderLinesToPdf(pdf, sheet.getSheetName(), List.of("(Empty sheet)"), false);
                } else {
                    renderTableToPdf(pdf, sheet.getSheetName(), rows, maxCols, context);
                }
            }
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertCsv(ToolInput input, Path outputPdf, boolean tsv, ToolExecutionContext context) throws Exception {
        CSVFormat fmt = tsv ? CSVFormat.TDF : CSVFormat.DEFAULT;
        List<List<String>> rows = new ArrayList<>();
        int maxCols = 0;
        try (Reader reader = Files.newBufferedReader(input.path(), StandardCharsets.UTF_8);
             CSVParser parser = fmt.parse(reader)) {
            for (CSVRecord rec : parser) {
                context.checkCancelled();
                List<String> row = new ArrayList<>(rec.size());
                rec.forEach(row::add);
                rows.add(row);
                maxCols = Math.max(maxCols, row.size());
            }
        }
        try (PDDocument pdf = new PDDocument()) {
            if (rows.isEmpty()) {
                renderLinesToPdf(pdf, input.fileName(), List.of("(Empty file)"), false);
            } else {
                renderTableToPdf(pdf, input.fileName(), rows, maxCols, context);
            }
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertDocx(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        try (InputStream in = Files.newInputStream(input.path());
             XWPFDocument doc = new XWPFDocument(in);
             PDDocument pdf = new PDDocument()) {
            List<TextBlock> blocks = new ArrayList<>();
            for (IBodyElement el : doc.getBodyElements()) {
                context.checkCancelled();
                if (el instanceof XWPFParagraph p) {
                    String text = p.getText();
                    if (text == null || text.isBlank()) {
                        blocks.add(new TextBlock("", false, 10f));
                    } else {
                        String style = p.getStyle() != null ? p.getStyle().toLowerCase() : "";
                        boolean isHeading = style.startsWith("heading") || style.equals("title");
                        blocks.add(new TextBlock(text, isHeading, isHeading ? 14f : 10.5f));
                    }
                } else if (el instanceof XWPFTable table) {
                    for (XWPFTableRow tr : table.getRows()) {
                        String joined = tr.getTableCells().stream()
                                .map(cell -> cell.getText().replace("\n", " ").trim())
                                .reduce((a, b) -> a + " | " + b)
                                .orElse("");
                        blocks.add(new TextBlock(joined, false, 9.5f));
                    }
                    blocks.add(new TextBlock("", false, 8f));
                }
            }
            if (blocks.isEmpty()) {
                blocks.add(new TextBlock("(Empty document)", false, 10.5f));
            }
            renderBlocksToPdf(pdf, blocks, context);
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertDoc(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        try (InputStream in = Files.newInputStream(input.path());
             HWPFDocument doc = new HWPFDocument(in);
             WordExtractor extractor = new WordExtractor(doc);
             PDDocument pdf = new PDDocument()) {
            List<TextBlock> blocks = new ArrayList<>();
            for (String para : extractor.getParagraphText()) {
                context.checkCancelled();
                blocks.add(new TextBlock(para == null ? "" : para.trim(), false, 10.5f));
            }
            renderBlocksToPdf(pdf, blocks, context);
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertPptx(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        try (InputStream in = Files.newInputStream(input.path());
             XMLSlideShow show = new XMLSlideShow(in);
             PDDocument pdf = new PDDocument()) {
            PDRectangle pageSize = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
            int idx = 1;
            for (XSLFSlide slide : show.getSlides()) {
                context.checkCancelled();
                PDPage page = new PDPage(pageSize);
                pdf.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                    float y = pageSize.getHeight() - MARGIN;
                    drawTextLine(cs, FONT_BOLD, 10f, MARGIN, y, "Slide " + idx++);
                    y -= 24f;
                    for (XSLFShape shape : slide.getShapes()) {
                        if (shape instanceof XSLFTextShape textShape) {
                            String txt = textShape.getText();
                            if (txt == null || txt.isBlank()) continue;
                            boolean isTitle = idx > 0 && y > pageSize.getHeight() - 90f;
                            y = drawWrappedParagraph(cs, isTitle ? FONT_BOLD : FONT_REGULAR,
                                    isTitle ? 18f : 12f, MARGIN, y, pageSize.getWidth() - 2 * MARGIN, txt);
                            y -= 10f;
                        } else if (shape instanceof XSLFPictureShape pic && y > 120f) {
                            try {
                                BufferedImage img = ImageIO.read(new ByteArrayInputStream(pic.getPictureData().getData()));
                                if (img != null) {
                                    PDImageXObject pdImg = LosslessFactory.createFromImage(pdf, img);
                                    float maxW = pageSize.getWidth() - 2 * MARGIN;
                                    float maxH = Math.max(80f, y - MARGIN);
                                    float scale = Math.min(maxW / img.getWidth(), maxH / img.getHeight());
                                    float w = img.getWidth() * Math.min(scale, 1f);
                                    float h = img.getHeight() * Math.min(scale, 1f);
                                    cs.drawImage(pdImg, MARGIN, y - h, w, h);
                                    y -= (h + 12f);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                        if (y < MARGIN + 20f) break;
                    }
                }
            }
            if (pdf.getNumberOfPages() == 0) {
                renderLinesToPdf(pdf, input.fileName(), List.of("(Empty presentation)"), true);
            }
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertPpt(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        try (InputStream in = Files.newInputStream(input.path());
             HSLFSlideShow show = new HSLFSlideShow(in);
             PDDocument pdf = new PDDocument()) {
            PDRectangle pageSize = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
            int idx = 1;
            for (HSLFSlide slide : show.getSlides()) {
                context.checkCancelled();
                PDPage page = new PDPage(pageSize);
                pdf.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                    float y = pageSize.getHeight() - MARGIN;
                    drawTextLine(cs, FONT_BOLD, 10f, MARGIN, y, "Slide " + idx++);
                    y -= 24f;
                    for (HSLFShape shape : slide.getShapes()) {
                        if (shape instanceof HSLFTextShape textShape) {
                            String txt = textShape.getText();
                            if (txt == null || txt.isBlank()) continue;
                            y = drawWrappedParagraph(cs, FONT_REGULAR, 12f, MARGIN, y, pageSize.getWidth() - 2 * MARGIN, txt);
                            y -= 10f;
                        } else if (shape instanceof HSLFPictureShape pic && y > 120f) {
                            try {
                                BufferedImage img = ImageIO.read(new ByteArrayInputStream(pic.getPictureData().getData()));
                                if (img != null) {
                                    PDImageXObject pdImg = LosslessFactory.createFromImage(pdf, img);
                                    float scale = Math.min((pageSize.getWidth() - 2 * MARGIN) / img.getWidth(),
                                            (y - MARGIN) / img.getHeight());
                                    float w = img.getWidth() * Math.min(scale, 1f);
                                    float h = img.getHeight() * Math.min(scale, 1f);
                                    cs.drawImage(pdImg, MARGIN, y - h, w, h);
                                    y -= (h + 12f);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                        if (y < MARGIN + 20f) break;
                    }
                }
            }
            if (pdf.getNumberOfPages() == 0) {
                renderLinesToPdf(pdf, input.fileName(), List.of("(Empty presentation)"), true);
            }
            pdf.save(outputPdf.toFile());
        }
    }

    private void convertPlainText(ToolInput input, Path outputPdf, ToolExecutionContext context) throws Exception {
        List<String> lines = Files.readAllLines(input.path(), StandardCharsets.UTF_8);
        boolean isMarkdown = FileTypeDetector.MIME_MD.equals(input.mimeType());
        List<TextBlock> blocks = new ArrayList<>();
        for (String line : lines) {
            context.checkCancelled();
            if (isMarkdown && line.startsWith("# ")) {
                blocks.add(new TextBlock(line.substring(2).trim(), true, 16f));
            } else if (isMarkdown && line.startsWith("## ")) {
                blocks.add(new TextBlock(line.substring(3).trim(), true, 13.5f));
            } else if (isMarkdown && line.startsWith("### ")) {
                blocks.add(new TextBlock(line.substring(4).trim(), true, 12f));
            } else {
                blocks.add(new TextBlock(line, false, 10.5f));
            }
        }
        if (blocks.isEmpty()) {
            blocks.add(new TextBlock("(Empty file)", false, 10.5f));
        }
        try (PDDocument pdf = new PDDocument()) {
            renderBlocksToPdf(pdf, blocks, context);
            pdf.save(outputPdf.toFile());
        }
    }

    private void renderTableToPdf(PDDocument pdf, String title, List<List<String>> rows, int maxCols,
                                  ToolExecutionContext context) throws IOException {
        boolean landscape = maxCols > 5;
        PDRectangle pageSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;
        float tableWidth = pageSize.getWidth() - 2 * MARGIN;
        int cols = Math.max(1, maxCols);
        float colWidth = tableWidth / cols;
        float fontSize = Math.max(6.5f, Math.min(9.5f, 80f / cols));
        float rowHeight = fontSize + 10f;

        PDPage page = new PDPage(pageSize);
        pdf.addPage(page);
        PDPageContentStream cs = new PDPageContentStream(pdf, page);
        float y = pageSize.getHeight() - MARGIN;
        try {
            drawTextLine(cs, FONT_BOLD, 12f, MARGIN, y, title);
            y -= 20f;
            for (int r = 0; r < rows.size(); r++) {
                context.checkCancelled();
                if (y - rowHeight < MARGIN) {
                    cs.close();
                    page = new PDPage(pageSize);
                    pdf.addPage(page);
                    cs = new PDPageContentStream(pdf, page);
                    y = pageSize.getHeight() - MARGIN;
                }
                if (r == 0) {
                    cs.setNonStrokingColor(new Color(235, 235, 235));
                    cs.addRect(MARGIN, y - rowHeight, tableWidth, rowHeight);
                    cs.fill();
                    cs.setNonStrokingColor(Color.BLACK);
                }
                cs.setStrokingColor(new Color(190, 190, 190));
                cs.setLineWidth(0.5f);
                cs.addRect(MARGIN, y - rowHeight, tableWidth, rowHeight);
                cs.stroke();

                List<String> row = rows.get(r);
                PDType1Font font = r == 0 ? FONT_BOLD : FONT_REGULAR;
                for (int c = 0; c < cols; c++) {
                    float cellX = MARGIN + c * colWidth;
                    if (c > 0) {
                        cs.moveTo(cellX, y);
                        cs.lineTo(cellX, y - rowHeight);
                        cs.stroke();
                    }
                    String raw = c < row.size() ? row.get(c) : "";
                    String fitted = truncateToWidth(sanitize(raw), font, fontSize, colWidth - 6f);
                    drawTextLine(cs, font, fontSize, cellX + 3f, y - rowHeight + 4f, fitted);
                }
                y -= rowHeight;
            }
        } finally {
            cs.close();
        }
    }

    private void renderBlocksToPdf(PDDocument pdf, List<TextBlock> blocks, ToolExecutionContext context) throws IOException {
        PDRectangle pageSize = PDRectangle.A4;
        float maxWidth = pageSize.getWidth() - 2 * MARGIN;
        PDPage page = new PDPage(pageSize);
        pdf.addPage(page);
        PDPageContentStream cs = new PDPageContentStream(pdf, page);
        float y = pageSize.getHeight() - MARGIN;
        try {
            for (TextBlock block : blocks) {
                context.checkCancelled();
                if (block.text().isEmpty()) {
                    y -= block.fontSize() * 0.8f;
                    continue;
                }
                PDType1Font font = block.bold() ? FONT_BOLD : FONT_REGULAR;
                float leading = block.fontSize() * 1.4f;
                for (String wrapped : wrapText(block.text(), font, block.fontSize(), maxWidth)) {
                    if (y - leading < MARGIN) {
                        cs.close();
                        page = new PDPage(pageSize);
                        pdf.addPage(page);
                        cs = new PDPageContentStream(pdf, page);
                        y = pageSize.getHeight() - MARGIN;
                    }
                    drawTextLine(cs, font, block.fontSize(), MARGIN, y, wrapped);
                    y -= leading;
                }
                if (block.bold()) {
                    y -= 4f;
                }
            }
        } finally {
            cs.close();
        }
    }

    private void renderLinesToPdf(PDDocument pdf, String title, List<String> lines, boolean landscape) throws IOException {
        PDRectangle pageSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;
        PDPage page = new PDPage(pageSize);
        pdf.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
            float y = pageSize.getHeight() - MARGIN;
            drawTextLine(cs, FONT_BOLD, 13f, MARGIN, y, title);
            y -= 20f;
            for (String line : lines) {
                drawTextLine(cs, FONT_REGULAR, 10.5f, MARGIN, y, line);
                y -= 15f;
            }
        }
    }

    private float drawWrappedParagraph(PDPageContentStream cs, PDType1Font font, float size,
                                       float x, float y, float maxWidth, String text) throws IOException {
        float leading = size * 1.35f;
        for (String line : wrapText(text, font, size, maxWidth)) {
            if (y < MARGIN) break;
            drawTextLine(cs, font, size, x, y, line);
            y -= leading;
        }
        return y;
    }

    private void drawTextLine(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String raw) throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(sanitize(raw));
        cs.endText();
    }

    private List<String> wrapText(String raw, PDType1Font font, float size, float maxWidth) throws IOException {
        List<String> out = new ArrayList<>();
        for (String paragraph : raw.replace("\r\n", "\n").replace("\r", "\n").split("\n")) {
            String clean = sanitize(paragraph);
            if (clean.isEmpty()) {
                out.add("");
                continue;
            }
            String[] words = clean.split("\\s+");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (stringWidth(font, size, candidate) <= maxWidth) {
                    line.setLength(0);
                    line.append(candidate);
                } else {
                    if (!line.isEmpty()) {
                        out.add(line.toString());
                    }
                    line.setLength(0);
                    line.append(truncateToWidth(word, font, size, maxWidth));
                }
            }
            if (!line.isEmpty()) {
                out.add(line.toString());
            }
        }
        return out;
    }

    private String truncateToWidth(String text, PDType1Font font, float size, float maxWidth) throws IOException {
        if (stringWidth(font, size, text) <= maxWidth) {
            return text;
        }
        String candidate = text;
        while (candidate.length() > 1 && stringWidth(font, size, candidate + "...") > maxWidth) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return candidate + "...";
    }

    private float stringWidth(PDType1Font font, float size, String text) throws IOException {
        return (font.getStringWidth(text) / 1000f) * size;
    }

    static String sanitize(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '\t') {
                sb.append("  ");
            } else if (ch >= 0x20 && ch <= 0x7E) {
                sb.append(ch);
            } else if (ch == '\u2018' || ch == '\u2019') {
                sb.append('\'');
            } else if (ch == '\u201C' || ch == '\u201D') {
                sb.append('"');
            } else if (ch == '\u2013' || ch == '\u2014') {
                sb.append('-');
            } else if (ch == '\u2022') {
                sb.append('*');
            } else if (ch == '\u2026') {
                sb.append("...");
            } else if (ch >= 0xA0 && ch <= 0xFF) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private record TextBlock(String text, boolean bold, float fontSize) {
    }
}
