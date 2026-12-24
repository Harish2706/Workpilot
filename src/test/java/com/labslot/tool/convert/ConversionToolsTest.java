package com.labslot.tool.convert;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.impl.convert.DocumentToPdfTool;
import com.labslot.tool.impl.convert.ImagesToPdfTool;
import com.labslot.tool.impl.convert.PresentationToPdfTool;
import com.labslot.tool.impl.convert.SpreadsheetToPdfTool;
import com.labslot.tool.impl.pdf.PdfToImagesTool;
import com.labslot.tool.impl.pdf.ReorderPdfTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ConversionToolsTest {

    @TempDir
    Path tempDir;

    private HybridOfficeToPdfRouter javaRouter() {
        return new HybridOfficeToPdfRouter(
                new LibreOfficeToPdfConverter("soffice", 5),
                new PureJavaOfficeToPdfConverter(),
                "java"
        );
    }

    @Test
    void convertsDocxXlsxCsvPptxAndMdToPdf() throws Exception {
        HybridOfficeToPdfRouter router = javaRouter();

        // DOCX
        Path docx = tempDir.resolve("report.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(docx)) {
            var p = doc.createParagraph();
            p.createRun().setText("Quarterly Summary Report");
            doc.write(out);
        }
        ToolResult docPdf = new DocumentToPdfTool(router).execute(ctx(docx, "report.docx", FileTypeDetector.MIME_DOCX));
        assertThat(docPdf.summary()).containsEntry("engine", "pure-java").containsEntry("pageCount", 1);

        // XLSX
        Path xlsx = tempDir.resolve("sales.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var s = wb.createSheet("Q1");
            var h = s.createRow(0);
            h.createCell(0).setCellValue("Item");
            h.createCell(1).setCellValue("Amount");
            var r = s.createRow(1);
            r.createCell(0).setCellValue("Widgets");
            r.createCell(1).setCellValue("420");
            wb.write(out);
        }
        ToolResult xlsxPdf = new SpreadsheetToPdfTool(router).execute(ctx(xlsx, "sales.xlsx", FileTypeDetector.MIME_XLSX));
        assertThat(xlsxPdf.summary()).containsEntry("pageCount", 1);

        // CSV
        Path csv = tempDir.resolve("list.csv");
        Files.writeString(csv, "id,name\n1,Alice\n2,Bob\n", StandardCharsets.UTF_8);
        ToolResult csvPdf = new SpreadsheetToPdfTool(router).execute(ctx(csv, "list.csv", FileTypeDetector.MIME_CSV));
        assertThat(csvPdf.summary()).containsEntry("pageCount", 1);

        // PPTX
        Path pptx = tempDir.resolve("deck.pptx");
        try (XMLSlideShow show = new XMLSlideShow(); OutputStream out = Files.newOutputStream(pptx)) {
            XSLFSlide slide = show.createSlide();
            XSLFTextBox box = slide.createTextBox();
            box.setText("WorkPilot Launch Deck");
            show.write(out);
        }
        ToolResult pptPdf = new PresentationToPdfTool(router).execute(ctx(pptx, "deck.pptx", FileTypeDetector.MIME_PPTX));
        assertThat(pptPdf.summary()).containsEntry("pageCount", 1);

        // Markdown
        Path md = tempDir.resolve("notes.md");
        Files.writeString(md, "# Hello\nSome markdown body text.\n", StandardCharsets.UTF_8);
        ToolResult mdPdf = new DocumentToPdfTool(router).execute(ctx(md, "notes.md", FileTypeDetector.MIME_MD));
        assertThat(mdPdf.summary()).containsEntry("pageCount", 1);
    }

    @Test
    void convertsImageToPdfRendersBackToImagesAndReordersPages() throws Exception {
        Path png = tempDir.resolve("photo.png");
        BufferedImage img = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, 320, 200);
        g.dispose();
        ImageIO.write(img, "png", png.toFile());

        ToolResult imgPdf = new ImagesToPdfTool().execute(ctx(png, "photo.png", FileTypeDetector.MIME_PNG));
        assertThat(imgPdf.summary()).containsEntry("pageCount", 1);

        ToolResult backToImages = new PdfToImagesTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(imgPdf.outputs().get(0).path(), "photo.pdf", FileTypeDetector.MIME_PDF, 100)),
                Map.of("format", "png", "dpi", 96),
                tempDir,
                null
        ));
        assertThat(backToImages.summary()).containsEntry("entryCount", 1);

        // Create 3-page PDF and reorder 3,1,2
        Path multi = tempDir.resolve("multi.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (int i = 1; i <= 3; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText("PAGE_" + i);
                    cs.endText();
                }
            }
            doc.save(multi.toFile());
        }

        ToolResult reordered = new ReorderPdfTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(multi, "multi.pdf", FileTypeDetector.MIME_PDF, 100)),
                Map.of("pageOrder", "3,1,2"),
                tempDir,
                null
        ));
        assertThat(reordered.summary()).containsEntry("pageCount", 3);
        try (PDDocument outDoc = Loader.loadPDF(reordered.outputs().get(0).path().toFile())) {
            String firstPageText = new PDFTextStripper() {{ setStartPage(1); setEndPage(1); }}.getText(outDoc);
            assertThat(firstPageText).contains("PAGE_3");
        }
    }

    private ToolExecutionContext ctx(Path file, String name, String mime) throws Exception {
        return new ToolExecutionContext(
                List.of(new ToolInput(file, name, mime, Files.size(file))),
                Map.of(),
                tempDir,
                null
        );
    }
}
