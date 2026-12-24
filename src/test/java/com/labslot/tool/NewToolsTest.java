package com.labslot.tool;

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
import com.labslot.tool.impl.convert.ExtractDocumentTextTool;
import com.labslot.tool.impl.image.CompressImageTool;
import com.labslot.tool.impl.image.ConvertImageTool;
import com.labslot.tool.impl.image.ResizeImageTool;
import com.labslot.tool.impl.image.RotateImageTool;
import com.labslot.tool.impl.pdf.PageNumbersPdfTool;
import com.labslot.tool.impl.pdf.WatermarkPdfTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class NewToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void resizeCompressConvertAndRotateImage() throws Exception {
        Path png = createPng(tempDir.resolve("sample.png"), 400, 200);
        ToolInput input = new ToolInput(png, "sample.png", FileTypeDetector.MIME_PNG, Files.size(png));

        ToolResult resized = new ResizeImageTool().execute(new ToolExecutionContext(
                List.of(input), Map.of("width", 200), tempDir, null));
        BufferedImage rImg = ImageIO.read(resized.outputs().get(0).path().toFile());
        assertThat(rImg.getWidth()).isEqualTo(200);
        assertThat(rImg.getHeight()).isEqualTo(100);

        ToolResult compressed = new CompressImageTool().execute(new ToolExecutionContext(
                List.of(input), Map.of("quality", 60), tempDir, null));
        assertThat(compressed.outputs().get(0).mimeType()).isEqualTo(FileTypeDetector.MIME_JPEG);
        assertThat(Files.size(compressed.outputs().get(0).path())).isGreaterThan(0);

        ToolResult converted = new ConvertImageTool().execute(new ToolExecutionContext(
                List.of(input), Map.of("format", "jpg"), tempDir, null));
        assertThat(converted.outputs().get(0).fileName()).endsWith(".jpg");

        ToolResult rotated = new RotateImageTool().execute(new ToolExecutionContext(
                List.of(input), Map.of("degrees", 90), tempDir, null));
        BufferedImage rotImg = ImageIO.read(rotated.outputs().get(0).path().toFile());
        assertThat(rotImg.getWidth()).isEqualTo(200);
        assertThat(rotImg.getHeight()).isEqualTo(400);
    }

    @Test
    void watermarkAndPageNumbersPdf() throws Exception {
        Path pdf = tempDir.resolve("doc.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(pdf.toFile());
        }
        ToolInput input = new ToolInput(pdf, "doc.pdf", FileTypeDetector.MIME_PDF, Files.size(pdf));

        ToolResult wm = new WatermarkPdfTool().execute(new ToolExecutionContext(
                List.of(input), Map.of("text", "DRAFT"), tempDir, null));
        try (PDDocument out = Loader.loadPDF(wm.outputs().get(0).path().toFile())) {
            String text = new PDFTextStripper().getText(out);
            assertThat(text).contains("DRAFT");
            assertThat(out.getNumberOfPages()).isEqualTo(2);
        }

        ToolResult numbered = new PageNumbersPdfTool().execute(new ToolExecutionContext(
                List.of(input), Map.of(), tempDir, null));
        try (PDDocument out = Loader.loadPDF(numbered.outputs().get(0).path().toFile())) {
            String text = new PDFTextStripper().getText(out);
            assertThat(text).contains("Page 1 of 2");
            assertThat(text).contains("Page 2 of 2");
        }
    }

    @Test
    void extractDocumentTextFromDocxAndMd() throws Exception {
        Path docx = tempDir.resolve("memo.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(docx)) {
            doc.createParagraph().createRun().setText("Quarterly Review 2026");
            doc.write(out);
        }
        ToolResult res = new ExtractDocumentTextTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(docx, "memo.docx", FileTypeDetector.MIME_DOCX, Files.size(docx))),
                Map.of(), tempDir, null));
        assertThat(Files.readString(res.outputs().get(0).path(), StandardCharsets.UTF_8))
                .contains("Quarterly Review 2026");

        Path md = tempDir.resolve("notes.md");
        Files.writeString(md, "# Hello\nWorld", StandardCharsets.UTF_8);
        ToolResult mdRes = new ExtractDocumentTextTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(md, "notes.md", FileTypeDetector.MIME_MD, Files.size(md))),
                Map.of(), tempDir, null));
        assertThat(Files.readString(mdRes.outputs().get(0).path(), StandardCharsets.UTF_8))
                .contains("# Hello");
    }

    private Path createPng(Path target, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "png", target.toFile());
        return target;
    }
}
