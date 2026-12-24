package com.labslot.tool.impl.pdf;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;

@Component
public class PdfToImagesTool implements WorkPilotTool {

    private static final int MAX_PAGES = 50;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "pdf_to_images",
            "PDF",
            "PDF to Images",
            "Renders PDF pages as PNG or JPG images bundled inside a ZIP archive (capped at 50 pages / 150 DPI).",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_ZIP),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("format", "string", "Image format (png/jpg)", false, "png", "Output image format: png or jpg."),
                    new ToolDescriptor.ParamSpec("dpi", "number", "DPI (72–200)", false, 150, "Render resolution in DPI.")
            ),
            "ZIP archive containing rendered page images"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("pdf_to_images requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String format = context.stringParam("format", "png").toLowerCase();
        if (!format.equals("png") && !format.equals("jpg") && !format.equals("jpeg")) {
            throw new BadRequestException("format must be 'png' or 'jpg'");
        }
        String imageIoFmt = format.equals("jpeg") ? "jpg" : format;
        int dpi = Math.max(72, Math.min(200, context.intParam("dpi", 150)));
        String baseName = FilenameSanitizer.stripExtension(input.fileName());
        String outName = context.outputNameParam(baseName + "_images.zip", ".zip");
        Path zipPath = context.workDir().resolve(outName);

        int rendered;
        try (PDDocument doc = Loader.loadPDF(input.path().toFile());
             ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            int pages = doc.getNumberOfPages();
            if (pages > MAX_PAGES) {
                throw new BadRequestException("PDF has " + pages + " pages (max " + MAX_PAGES + " pages for pdf_to_images). Split it first.");
            }
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int i = 0; i < pages; i++) {
                context.checkCancelled();
                BufferedImage img = renderer.renderImageWithDPI(i, dpi);
                String entryName = String.format("%s_page_%02d.%s", baseName, i + 1, imageIoFmt);
                Path tmpImg = context.workDir().resolve(entryName);
                ImageIO.write(img, imageIoFmt.equals("jpg") ? "jpeg" : "png", tmpImg.toFile());
                zos.putNextEntry(new ZipEntry(entryName));
                Files.copy(tmpImg, zos);
                zos.closeEntry();
                Files.deleteIfExists(tmpImg);
            }
            rendered = pages;
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", rendered);
        meta.put("entryCount", rendered);
        meta.put("format", imageIoFmt);
        meta.put("dpi", dpi);
        meta.put("sizeBytes", Files.size(zipPath));
        return ToolResult.of(List.of(new ToolOutput(zipPath, outName, FileTypeDetector.MIME_ZIP, meta)), meta);
    }
}
