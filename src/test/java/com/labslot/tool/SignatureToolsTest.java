package com.labslot.tool;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.labslot.file.FileTypeDetector;
import com.labslot.tool.impl.image.ExtractSignatureTool;
import com.labslot.tool.impl.pdf.EmbedSignaturePdfTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureToolsTest {

    @TempDir
    Path tempDir;

    @Test
    void extractsTransparentSignatureAndEmbedsOnLastPageOfPdf() throws Exception {
        // Create white paper image with dark signature strokes and a single grain dot
        Path paper = tempDir.resolve("sig_paper.png");
        BufferedImage img = new BufferedImage(300, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 300, 120);
        // Dark signature curve
        g.setColor(new Color(20, 20, 35));
        g.fillRect(60, 45, 160, 12);
        g.fillRect(100, 30, 14, 50);
        // Single speckle grain dot
        img.setRGB(10, 10, 0x000000);
        g.dispose();
        ImageIO.write(img, "png", paper.toFile());

        ToolResult extracted = new ExtractSignatureTool().execute(new ToolExecutionContext(
                List.of(new ToolInput(paper, "sig_paper.png", FileTypeDetector.MIME_PNG, Files.size(paper))),
                Map.of("threshold", 185, "despeckle", "true", "largestCluster", "true", "inkColor", "blue"),
                tempDir,
                null
        ));
        Path sigPng = extracted.outputs().get(0).path();
        BufferedImage sigOut = ImageIO.read(sigPng.toFile());
        assertThat(sigOut.getWidth()).isLessThan(260); // cropped tightly around ink cluster!
        assertThat((sigOut.getRGB(0, 0) >>> 24) & 0xFF).isZero(); // transparent background

        // Embed signature into 2-page PDF (last page only)
        Path pdf = tempDir.resolve("contract.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(pdf.toFile());
        }

        ToolResult signed = new EmbedSignaturePdfTool().execute(new ToolExecutionContext(
                List.of(
                        new ToolInput(pdf, "contract.pdf", FileTypeDetector.MIME_PDF, Files.size(pdf)),
                        new ToolInput(sigPng, "sig.png", FileTypeDetector.MIME_PNG, Files.size(sigPng))
                ),
                Map.of("pageMode", "last", "xRatio", 0.6, "yRatio", 0.78, "widthRatio", 0.25, "opacity", 0.9),
                tempDir,
                null
        ));
        assertThat(signed.summary()).containsEntry("stampedPages", 1);
        try (PDDocument doc = Loader.loadPDF(signed.outputs().get(0).path().toFile())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
        }
    }
}
