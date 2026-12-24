package com.labslot.tool.impl.convert;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

@Component
public class ImagesToPdfTool implements WorkPilotTool {

    private static final float MARGIN = 24f;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "images_to_pdf",
            "CONVERT",
            "Images to PDF",
            "Converts 1 or more PNG, JPG, JPEG, or WebP images into a PDF with clean page fitting.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            20,
            List.of(new ToolDescriptor.ParamSpec("outputFileName", "string", "Output PDF name", false, "", "Optional PDF file name.")),
            "PDF containing one fitted page per image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.isEmpty()) {
            throw new BadRequestException("images_to_pdf requires at least 1 image file");
        }
        for (ToolInput input : inputs) {
            if (!FileTypeDetector.IMAGE_MIMES.contains(input.mimeType())) {
                throw new BadRequestException("images_to_pdf only accepts PNG/JPG/JPEG/WebP images, got: " + input.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        String defaultName = context.inputs().size() == 1
                ? FilenameSanitizer.stripExtension(context.inputs().get(0).fileName()) + ".pdf"
                : "images.pdf";
        String outName = context.outputNameParam(defaultName, ".pdf");
        Path outPath = context.workDir().resolve(outName);

        try (PDDocument pdf = new PDDocument()) {
            for (ToolInput input : context.inputs()) {
                context.checkCancelled();
                BufferedImage img = ImageIO.read(input.path().toFile());
                if (img == null) {
                    throw new BadRequestException("Could not decode image file: " + input.fileName());
                }
                boolean landscape = img.getWidth() > img.getHeight();
                PDRectangle pageSize = landscape
                        ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                        : PDRectangle.A4;
                PDPage page = new PDPage(pageSize);
                pdf.addPage(page);

                float availW = pageSize.getWidth() - 2 * MARGIN;
                float availH = pageSize.getHeight() - 2 * MARGIN;
                float scale = Math.min(availW / img.getWidth(), availH / img.getHeight());
                float drawW = img.getWidth() * scale;
                float drawH = img.getHeight() * scale;
                float drawX = (pageSize.getWidth() - drawW) / 2f;
                float drawY = (pageSize.getHeight() - drawH) / 2f;

                PDImageXObject pdImage = LosslessFactory.createFromImage(pdf, img);
                try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                    cs.drawImage(pdImage, drawX, drawY, drawW, drawH);
                }
            }
            pdf.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", context.inputs().size());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
