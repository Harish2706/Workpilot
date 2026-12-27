package com.labslot.tool.impl.pdf;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;
import org.springframework.stereotype.Component;

@Component
public class WatermarkPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "watermark_pdf",
            "PDF",
            "Watermark PDF",
            "Stamps a clean diagonal semi-transparent text watermark across every page of a PDF.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("text", "string", "Watermark Text", false, "CONFIDENTIAL", "Short text to stamp across each page."),
                    new ToolDescriptor.ParamSpec("position", "string", "Position (diagonal, center, top, bottom)", false, "diagonal", "Placement on page."),
                    new ToolDescriptor.ParamSpec("opacity", "number", "Opacity (0.05–0.9)", false, 0.2, "Transparency level."),
                    new ToolDescriptor.ParamSpec("fontSize", "number", "Font Size (optional)", false, 0, "0 = auto-fit page width."),
                    new ToolDescriptor.ParamSpec("rotation", "number", "Rotation Degrees", false, 35, "Angle in degrees (0 for horizontal)."),
                    new ToolDescriptor.ParamSpec("pages", "string", "Pages (e.g. 'all', '1,3', 'last')", false, "all", "Target pages for watermark.")
            ),
            "Watermarked PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("watermark_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String rawText = context.stringParam("text", "CONFIDENTIAL");
        String text = rawText.replaceAll("[^\\x20-\\x7E]", "").trim();
        if (text.isEmpty()) {
            text = "CONFIDENTIAL";
        }
        if (text.length() > 48) {
            text = text.substring(0, 48);
        }

        String position = context.stringParam("position", "diagonal").trim().toLowerCase(Locale.ROOT);
        float opacity = 0.20f;
        try {
            Object rawOp = context.params().get("opacity");
            if (rawOp != null && !rawOp.toString().isBlank()) {
                opacity = Float.parseFloat(rawOp.toString().trim());
            }
        } catch (NumberFormatException ignored) {
            opacity = 0.20f;
        }
        opacity = Math.max(0.05f, Math.min(0.90f, opacity));

        float customFontSize = 0f;
        try {
            Object rawFs = context.params().get("fontSize");
            if (rawFs != null && !rawFs.toString().isBlank()) {
                customFontSize = Float.parseFloat(rawFs.toString().trim());
            }
        } catch (NumberFormatException ignored) {
            customFontSize = 0f;
        }

        double rotDeg = "diagonal".equals(position) ? 35d : 0d;
        Object rawRot = context.params().get("rotation");
        if (rawRot != null && !rawRot.toString().isBlank()) {
            try {
                rotDeg = Double.parseDouble(rawRot.toString().trim());
            } catch (NumberFormatException ignored) {
                // keep default
            }
        }
        String pagesSpec = context.stringParam("pages", "all");

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_watermarked.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            pageCount = doc.getNumberOfPages();
            Set<Integer> targets = PageRangeResolver.resolve(
                    (pagesSpec == null || pagesSpec.isBlank()) ? "all" : pagesSpec,
                    pageCount
            );
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(opacity);

            for (int p : targets) {
                context.checkCancelled();
                PDPage page = doc.getPage(p - 1);
                PDRectangle box = page.getMediaBox();
                float fontSize = customFontSize > 4f
                        ? Math.min(120f, customFontSize)
                        : ("diagonal".equals(position) || "center".equals(position)
                                ? Math.max(24f, Math.min(54f, box.getWidth() / Math.max(6, text.length()) * 1.15f))
                                : 18f);
                float textWidth = font.getStringWidth(text) / 1000f * fontSize;
                float cx = box.getWidth() / 2f;
                float cy = switch (position) {
                    case "top" -> box.getHeight() - fontSize - 28f;
                    case "bottom" -> fontSize + 24f;
                    default -> box.getHeight() / 2f;
                };

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setGraphicsStateParameters(gs);
                    cs.setNonStrokingColor(new Color(90, 90, 90));
                    cs.beginText();
                    cs.setFont(font, fontSize);
                    Matrix matrix = Matrix.getTranslateInstance(cx, cy);
                    matrix.concatenate(Matrix.getRotateInstance(Math.toRadians(rotDeg), 0, 0));
                    matrix.concatenate(Matrix.getTranslateInstance(-textWidth / 2f, -fontSize / 3f));
                    cs.setTextMatrix(matrix);
                    cs.showText(text);
                    cs.endText();
                }
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("watermarkText", text);
        meta.put("position", position);
        meta.put("opacity", opacity);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
