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
import com.labslot.tool.impl.convert.MarkdownToPdfTool;
import com.labslot.tool.impl.convert.RemoveOfficeMetadataTool;
import com.labslot.tool.impl.convert.WordToMarkdownTool;
import com.labslot.tool.impl.image.BatchImageProcessTool;
import com.labslot.tool.impl.image.BlurRedactImageTool;
import com.labslot.tool.impl.image.CropImageTool;
import com.labslot.tool.impl.image.ImageWatermarkTool;
import com.labslot.tool.impl.image.RemoveImageMetadataTool;
import com.labslot.tool.impl.image.RemoveWhiteBgTool;
import com.labslot.tool.impl.spreadsheet.CleanCsvExcelTool;
import com.labslot.tool.impl.spreadsheet.MergeCsvColumnsTool;
import com.labslot.tool.impl.spreadsheet.SplitCsvColumnsTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class NewMediaAndDataToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void allSixNewImageTools() throws Exception {
        Path png = tempDir.resolve("sig.png");
        BufferedImage img = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 400, 200);
        g.setColor(Color.BLACK);
        g.fillRect(150, 80, 100, 40);
        g.dispose();
        ImageIO.write(img, "png", png.toFile());
        ToolInput in = new ToolInput(png, "sig.png", FileTypeDetector.MIME_PNG, Files.size(png));

        ToolResult cropped = new CropImageTool().execute(ctx(List.of(in), Map.of("ratio", "1:1", "circle", "true")));
        BufferedImage cImg = ImageIO.read(cropped.outputs().get(0).path().toFile());
        assertThat(cImg.getWidth()).isEqualTo(200);
        assertThat(cImg.getHeight()).isEqualTo(200);

        ToolResult transparent = new RemoveWhiteBgTool().execute(ctx(List.of(in), Map.of("tolerance", 30)));
        BufferedImage tImg = ImageIO.read(transparent.outputs().get(0).path().toFile());
        assertThat((tImg.getRGB(5, 5) >>> 24) & 0xFF).isZero(); // corner pixel transparent
        assertThat((long) transparent.summary().get("pixelsCleared")).isGreaterThan(0L);

        ToolResult blurred = new BlurRedactImageTool().execute(ctx(List.of(in), Map.of("regions", "10,10,40,40", "mode", "pixelate")));
        assertThat(Files.size(blurred.outputs().get(0).path())).isGreaterThan(0);

        ToolResult stripped = new RemoveImageMetadataTool().execute(ctx(List.of(in), Map.of()));
        assertThat(stripped.summary()).containsEntry("metadataRemoved", true);

        ToolResult wm = new ImageWatermarkTool().execute(ctx(List.of(in), Map.of("text", "SAMPLE")));
        assertThat(Files.size(wm.outputs().get(0).path())).isGreaterThan(0);

        ToolResult batch = new BatchImageProcessTool().execute(ctx(List.of(in), Map.of("width", 200, "format", "jpg", "quality", 75)));
        assertThat(batch.outputs().get(0).mimeType()).isEqualTo(FileTypeDetector.MIME_ZIP);
        assertThat(batch.summary()).containsEntry("processedCount", 1);
    }

    @Test
    void cleanSplitAndMergeCsvColumns() throws Exception {
        Path csv = tempDir.resolve("people.csv");
        Files.writeString(csv, "Full Name , Age \nAlice Smith, 30 \n,,\nAlice Smith, 30\nBob Jones, 25\n", StandardCharsets.UTF_8);
        ToolInput in = new ToolInput(csv, "people.csv", FileTypeDetector.MIME_CSV, Files.size(csv));

        ToolResult cleaned = new CleanCsvExcelTool().execute(ctx(List.of(in), Map.of("normalizeHeaders", "true", "deduplicate", "true")));
        String cleanedText = Files.readString(cleaned.outputs().get(0).path(), StandardCharsets.UTF_8);
        assertThat(cleanedText).contains("full_name,age").contains("Alice Smith").contains("Bob Jones");
        assertThat(cleaned.summary()).containsEntry("emptyRowsDropped", 1).containsEntry("duplicatesDropped", 1);

        ToolInput cleanIn = new ToolInput(cleaned.outputs().get(0).path(), "cleaned.csv", FileTypeDetector.MIME_CSV, Files.size(cleaned.outputs().get(0).path()));
        ToolResult split = new SplitCsvColumnsTool().execute(ctx(List.of(cleanIn), Map.of("column", "full_name", "delimiter", " ")));
        String splitText = Files.readString(split.outputs().get(0).path(), StandardCharsets.UTF_8);
        assertThat(splitText).contains("full_name_part1").contains("Alice,Smith");

        ToolInput splitIn = new ToolInput(split.outputs().get(0).path(), "split.csv", FileTypeDetector.MIME_CSV, Files.size(split.outputs().get(0).path()));
        ToolResult merged = new MergeCsvColumnsTool().execute(ctx(List.of(splitIn), Map.of("columns", "full_name_part1,full_name_part2", "separator", " ", "targetName", "combined")));
        assertThat(Files.readString(merged.outputs().get(0).path(), StandardCharsets.UTF_8)).contains("combined").contains("Bob Jones");
    }

    @Test
    void markdownToPdfWordToMarkdownAndOfficeMetadataScrub() throws Exception {
        Path md = tempDir.resolve("guide.md");
        Files.writeString(md, "# WorkPilot Guide\n\n- Fast\n- Free\n\n**Bold line**", StandardCharsets.UTF_8);
        ToolResult mdPdf = new MarkdownToPdfTool().execute(ctx(List.of(
                new ToolInput(md, "guide.md", FileTypeDetector.MIME_MD, Files.size(md))), Map.of()));
        try (PDDocument doc = Loader.loadPDF(mdPdf.outputs().get(0).path().toFile())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("WorkPilot Guide");
        }

        Path docx = tempDir.resolve("memo.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(docx)) {
            doc.getProperties().getCoreProperties().setCreator("Secret Author");
            var h = doc.createParagraph();
            h.createRun().setText("Quarterly Update");
            doc.write(out);
        }
        ToolInput docxIn = new ToolInput(docx, "memo.docx", FileTypeDetector.MIME_DOCX, Files.size(docx));

        ToolResult toMd = new WordToMarkdownTool().execute(ctx(List.of(docxIn), Map.of()));
        assertThat(Files.readString(toMd.outputs().get(0).path(), StandardCharsets.UTF_8)).contains("Quarterly Update");

        ToolResult scrubbed = new RemoveOfficeMetadataTool().execute(ctx(List.of(docxIn), Map.of()));
        try (XWPFDocument check = new XWPFDocument(Files.newInputStream(scrubbed.outputs().get(0).path()))) {
            assertThat(check.getProperties().getCoreProperties().getCreator()).isNullOrEmpty();
        }
    }

    private ToolExecutionContext ctx(List<ToolInput> inputs, Map<String, Object> params) {
        return new ToolExecutionContext(inputs, params, tempDir, null);
    }
}
