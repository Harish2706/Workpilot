package com.labslot.tool.impl.pdf;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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
public class AddDateToPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "add_date_to_pdf",
            "PDF",
            "Add Date Stamp",
            "Stamps today's date (or a custom date string) in the corner of every page.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("dateText", "string", "Date text (optional)", false, "", "Leave blank to use today's date (YYYY-MM-DD).")
            ),
            "PDF with date stamp"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("add_date_to_pdf requires 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String raw = context.stringParam("dateText", LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
        String stamp = raw.replaceAll("[^\\x20-\\x7E]", "").trim();
        if (stamp.isEmpty()) stamp = LocalDate.now().toString();

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_dated.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int total;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            total = doc.getNumberOfPages();
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            float fontSize = 9.5f;
            float width = font.getStringWidth(stamp) / 1000f * fontSize;

            for (PDPage page : doc.getPages()) {
                PDRectangle box = page.getMediaBox();
                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setNonStrokingColor(new Color(70, 70, 70));
                    cs.beginText();
                    cs.setFont(font, fontSize);
                    cs.newLineAtOffset(box.getWidth() - width - 28f, box.getHeight() - 24f);
                    cs.showText(stamp);
                    cs.endText();
                }
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("dateText", stamp);
        meta.put("pageCount", total);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
