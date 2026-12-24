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
import org.springframework.stereotype.Component;

@Component
public class PdfHeaderFooterTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "pdf_header_footer",
            "PDF",
            "Header & Footer",
            "Stamps custom header and/or footer text on every page of a PDF.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("header", "string", "Header text", false, "", "Optional text centered at the top of every page."),
                    new ToolDescriptor.ParamSpec("footer", "string", "Footer text", false, "", "Optional text centered at the bottom of every page.")
            ),
            "PDF with header/footer stamped"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("pdf_header_footer requires 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String header = sanitize(context.stringParam("header", ""));
        String footer = sanitize(context.stringParam("footer", ""));
        if (header.isEmpty() && footer.isEmpty()) {
            throw new BadRequestException("Enter header text, footer text, or both.");
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_hf.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int total;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            total = doc.getNumberOfPages();
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            float fontSize = 9.5f;

            for (int i = 0; i < total; i++) {
                context.checkCancelled();
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getMediaBox();
                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setNonStrokingColor(new Color(65, 65, 65));
                    if (!header.isEmpty()) {
                        float hw = font.getStringWidth(header) / 1000f * fontSize;
                        cs.beginText();
                        cs.setFont(font, fontSize);
                        cs.newLineAtOffset((box.getWidth() - hw) / 2f, box.getHeight() - 24f);
                        cs.showText(header);
                        cs.endText();
                    }
                    if (!footer.isEmpty()) {
                        float fw = font.getStringWidth(footer) / 1000f * fontSize;
                        cs.beginText();
                        cs.setFont(font, fontSize);
                        cs.newLineAtOffset((box.getWidth() - fw) / 2f, 18f);
                        cs.showText(footer);
                        cs.endText();
                    }
                }
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", total);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private String sanitize(String s) {
        if (s == null) return "";
        return s.replaceAll("[^\\x20-\\x7E]", "").trim();
    }
}
