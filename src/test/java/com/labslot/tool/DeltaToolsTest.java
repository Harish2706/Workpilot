package com.labslot.tool;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.labslot.file.FileTypeDetector;
import com.labslot.tool.impl.convert.HtmlToPdfTool;
import com.labslot.tool.impl.convert.MarkdownToPdfTool;
import com.labslot.tool.impl.image.StitchImagesTool;
import com.labslot.tool.impl.pdf.AddDateToPdfTool;
import com.labslot.tool.impl.pdf.ComparePdfsTool;
import com.labslot.tool.impl.pdf.FlattenPdfFormTool;
import com.labslot.tool.impl.pdf.PdfHeaderFooterTool;
import com.labslot.tool.impl.pdf.RemovePdfWatermarkTool;
import com.labslot.tool.impl.spreadsheet.CsvToJsonTool;
import com.labslot.tool.impl.spreadsheet.JsonToCsvTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class DeltaToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void pdfHeaderFooterDateFlattenCompareAndRemoveWatermark() throws Exception {
        Path p1 = makePdf("a.pdf", "Line One");
        Path p2 = makePdf("b.pdf", "Line Two");
        ToolInput i1 = new ToolInput(p1, "a.pdf", FileTypeDetector.MIME_PDF, Files.size(p1));
        ToolInput i2 = new ToolInput(p2, "b.pdf", FileTypeDetector.MIME_PDF, Files.size(p2));

        ToolResult hf = new PdfHeaderFooterTool().execute(ctx(List.of(i1), Map.of("header", "TOP", "footer", "BOT")));
        try (PDDocument doc = Loader.loadPDF(hf.outputs().get(0).path().toFile())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("TOP").contains("BOT");
        }

        ToolResult dated = new AddDateToPdfTool().execute(ctx(List.of(i1), Map.of("dateText", "2026-12-23")));
        try (PDDocument doc = Loader.loadPDF(dated.outputs().get(0).path().toFile())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("2026-12-23");
        }

        ToolResult flat = new FlattenPdfFormTool().execute(ctx(List.of(i1), Map.of()));
        assertThat(flat.summary()).containsEntry("pageCount", 1);

        ToolResult diff = new ComparePdfsTool().execute(ctx(List.of(i1, i2), Map.of()));
        assertThat((int) diff.summary().get("differencesFound")).isGreaterThanOrEqualTo(1);
        assertThat(Files.readString(diff.outputs().get(0).path())).contains("Line One").contains("Line Two");

        ToolResult clean = new RemovePdfWatermarkTool().execute(ctx(List.of(i1), Map.of()));
        assertThat(clean.summary()).containsEntry("mode", "best-effort-safe");
    }

    @Test
    void csvJsonStitchAndHtmlToPdf() throws Exception {
        Path csv = tempDir.resolve("items.csv");
        Files.writeString(csv, "name,price\nPen,10\nBook,50\n", StandardCharsets.UTF_8);
        ToolResult jsonRes = new CsvToJsonTool().execute(
                ctx(List.of(new ToolInput(csv, "items.csv", FileTypeDetector.MIME_CSV, Files.size(csv))), Map.of()));
        String jsonText = Files.readString(jsonRes.outputs().get(0).path());
        assertThat(jsonText).contains("\"name\"").contains("\"Book\"");

        Path jsonFile = jsonRes.outputs().get(0).path();
        ToolResult backCsv = new JsonToCsvTool().execute(
                ctx(List.of(new ToolInput(jsonFile, "items.json", FileTypeDetector.MIME_JSON, Files.size(jsonFile))), Map.of()));
        assertThat(Files.readString(backCsv.outputs().get(0).path())).contains("name,price").contains("Pen,10");

        Path i1 = makePng("i1.png", 60, 40, Color.RED);
        Path i2 = makePng("i2.png", 80, 50, Color.BLUE);
        ToolResult stitched = new StitchImagesTool().execute(ctx(List.of(
                new ToolInput(i1, "i1.png", FileTypeDetector.MIME_PNG, Files.size(i1)),
                new ToolInput(i2, "i2.png", FileTypeDetector.MIME_PNG, Files.size(i2))
        ), Map.of("direction", "horizontal", "gap", 10)));
        BufferedImage sImg = ImageIO.read(stitched.outputs().get(0).path().toFile());
        assertThat(sImg.getWidth()).isEqualTo(150);
        assertThat(sImg.getHeight()).isEqualTo(50);

        Path html = tempDir.resolve("page.txt");
        Files.writeString(html, "<h1>Invoice</h1><script>alert(1)</script><p>Total: $99</p>", StandardCharsets.UTF_8);
        ToolResult htmlPdf = new HtmlToPdfTool(new MarkdownToPdfTool()).execute(
                ctx(List.of(new ToolInput(html, "page.txt", FileTypeDetector.MIME_TXT, Files.size(html))), Map.of()));
        try (PDDocument doc = Loader.loadPDF(htmlPdf.outputs().get(0).path().toFile())) {
            String txt = new PDFTextStripper().getText(doc);
            assertThat(txt).contains("Invoice").contains("Total: $99").doesNotContain("alert(1)");
        }
    }

    private Path makePdf(String name, String text) throws Exception {
        Path p = tempDir.resolve(name);
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text);
                cs.endText();
            }
            doc.save(p.toFile());
        }
        return p;
    }

    private Path makePng(String name, int w, int h, Color c) throws Exception {
        Path p = tempDir.resolve(name);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "png", p.toFile());
        return p;
    }

    private ToolExecutionContext ctx(List<ToolInput> inputs, Map<String, Object> params) {
        return new ToolExecutionContext(inputs, params, tempDir, null);
    }
}
