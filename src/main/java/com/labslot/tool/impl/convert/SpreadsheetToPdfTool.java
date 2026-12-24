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
public class SpreadsheetToPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "spreadsheet_to_pdf",
            "CONVERT",
            "Spreadsheet to PDF",
            "Converts Excel (.xlsx/.xls), CSV, or TSV files into a clean table PDF using the hybrid engine.",
            List.of("xlsx", "xls", "csv", "tsv"),
            List.of(FileTypeDetector.MIME_XLSX, FileTypeDetector.MIME_XLS, FileTypeDetector.MIME_CSV, FileTypeDetector.MIME_TSV),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(new ToolDescriptor.ParamSpec("outputFileName", "string", "Output PDF name", false, "", "Optional PDF file name.")),
            "PDF table document"
    );

    private final HybridOfficeToPdfRouter router;

    public SpreadsheetToPdfTool(HybridOfficeToPdfRouter router) {
        this.router = router;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.SPREADSHEET_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("spreadsheet_to_pdf requires 1 Excel/CSV/TSV file");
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
