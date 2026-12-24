package com.labslot.tool.impl.convert;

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
import com.labslot.tool.convert.HybridOfficeToPdfRouter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

@Component
public class DocumentToPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "document_to_pdf",
            "CONVERT",
            "Document to PDF",
            "Converts Word (.docx/.doc), TXT, or Markdown (.md) documents into PDF using the hybrid engine.",
            List.of("docx", "doc", "txt", "md"),
            List.of(FileTypeDetector.MIME_DOCX, FileTypeDetector.MIME_DOC, FileTypeDetector.MIME_TXT, FileTypeDetector.MIME_MD),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(new ToolDescriptor.ParamSpec("outputFileName", "string", "Output PDF name", false, "", "Optional PDF file name.")),
            "PDF document"
    );

    private final HybridOfficeToPdfRouter router;

    public DocumentToPdfTool(HybridOfficeToPdfRouter router) {
        this.router = router;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.DOCUMENT_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("document_to_pdf requires 1 Word, TXT, or Markdown file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String outName = context.outputNameParam(FilenameSanitizer.stripExtension(input.fileName()) + ".pdf", ".pdf");
        Path outPath = context.workDir().resolve(outName);
        String engine = router.convert(input, outPath, context);
        int pages;
        try (PDDocument doc = Loader.loadPDF(outPath.toFile())) {
            pages = doc.getNumberOfPages();
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("engine", engine);
        meta.put("pageCount", pages);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
