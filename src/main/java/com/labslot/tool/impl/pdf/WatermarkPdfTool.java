package com.labslot.tool.impl.pdf;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
                    new ToolDescriptor.ParamSpec("text", "string", "Watermark Text", false, "CONFIDENTIAL", "Short text to stamp diagonally across each page.")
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

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_watermarked.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.20f);

            for (PDPage page : doc.getPages()) {
                context.checkCancelled();
                PDRectangle box = page.getMediaBox();
                float fontSize = Math.max(24f, Math.min(54f, box.getWidth() / Math.max(6, text.length()) * 1.15f));
                float textWidth = font.getStringWidth(text) / 1000f * fontSize;
                float cx = box.getWidth() / 2f;
                float cy = box.getHeight() / 2f;

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setGraphicsStateParameters(gs);
                    cs.setNonStrokingColor(new Color(90, 90, 90));
                    cs.beginText();
                    cs.setFont(font, fontSize);
                    Matrix matrix = Matrix.getTranslateInstance(cx, cy);
                    matrix.concatenate(Matrix.getRotateInstance(Math.toRadians(35), 0, 0));
                    matrix.concatenate(Matrix.getTranslateInstance(-textWidth / 2f, -fontSize / 3f));
                    cs.setTextMatrix(matrix);
                    cs.showText(text);
                    cs.endText();
                }
            }
            pageCount = doc.getNumberOfPages();
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("watermarkText", text);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
