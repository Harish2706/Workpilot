package com.labslot.tool.impl.pdf;

import java.nio.charset.StandardCharsets;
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
import org.springframework.stereotype.Component;

@Component
public class ExtractPdfTextTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "extract_pdf_text",
            "PDF",
            "Extract PDF Text",
            "Extracts embedded text content from a PDF into a UTF-8 TXT file (no OCR in Phase 1).",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_TXT),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "", "Optional TXT file name.")
            ),
            "Plain-text (.txt) file containing extracted text"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("extract_pdf_text requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + ".txt",
                ".txt"
        );
        Path outPath = context.workDir().resolve(outName);

        String text;
        int pageCount;
        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            pageCount = doc.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            text = stripper.getText(doc);
        }
        Files.writeString(outPath, text, StandardCharsets.UTF_8);

        List<String> warnings = text.isBlank()
                ? List.of("No embedded text was found. This PDF may be scanned images (OCR is planned for Phase 4).")
                : List.of();

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("characterCount", text.length());
        meta.put("sizeBytes", Files.size(outPath));
        return new ToolResult(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_TXT, meta)), meta, warnings);
    }
}
