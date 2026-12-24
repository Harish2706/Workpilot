package com.labslot.tool.impl.pdf;

import java.io.OutputStream;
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
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Component;

@Component
public class PdfToWordTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "pdf_to_word",
            "PDF",
            "PDF to Word (Best-Effort)",
            "Converts selectable text from a PDF into an editable Word (.docx) document preserving pages and paragraphs. Best-effort for layout-heavy PDFs.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_DOCX),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output DOCX name", false, "", "Optional output file name.")
            ),
            "Editable Word (.docx) document"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("pdf_to_word requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".docx",
                ".docx"
        );
        Path outPath = context.workDir().resolve(outName);
        int pageCount;
        int paragraphCount = 0;

        try (PDDocument pdf = Loader.loadPDF(input.path().toFile());
             XWPFDocument docx = new XWPFDocument();
             OutputStream out = Files.newOutputStream(outPath)) {
            pageCount = pdf.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            for (int p = 1; p <= pageCount; p++) {
                context.checkCancelled();
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String text = stripper.getText(pdf);

                if (p > 1) {
                    XWPFParagraph pageBreak = docx.createParagraph();
                    pageBreak.setPageBreak(true);
                }

                if (text == null || text.isBlank()) {
                    continue;
                }
                String[] blocks = text.replace("\r\n", "\n").split("\n\\s*\n");
                for (String block : blocks) {
                    String cleaned = block.trim();
                    if (cleaned.isEmpty()) continue;
                    XWPFParagraph para = docx.createParagraph();
                    XWPFRun run = para.createRun();
                    run.setFontFamily("Calibri");
                    boolean looksLikeHeading = cleaned.length() < 80
                            && !cleaned.contains("\n")
                            && (cleaned.equals(cleaned.toUpperCase()) || cleaned.endsWith(":"));
                    if (looksLikeHeading) {
                        run.setBold(true);
                        run.setFontSize(13);
                    } else {
                        run.setFontSize(11);
                    }
                    String[] lines = cleaned.split("\n");
                    for (int i = 0; i < lines.length; i++) {
                        if (i > 0) run.addBreak();
                        run.setText(lines[i]);
                    }
                    paragraphCount++;
                }
            }
            docx.write(out);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("paragraphCount", paragraphCount);
        meta.put("mode", "best-effort-text");
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_DOCX, meta)), meta);
    }
}
