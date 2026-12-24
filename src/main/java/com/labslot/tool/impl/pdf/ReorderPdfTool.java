package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
import org.springframework.stereotype.Component;

@Component
public class ReorderPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "reorder_pdf",
            "PDF",
            "Reorder PDF Pages",
            "Reorders or selects pages in a PDF using a comma-separated sequence (e.g., '3,1,2' or 'reverse').",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("pageOrder", "string", "Page order (e.g. 3,1,2 or reverse)", true, "reverse", "Comma-separated 1-based page numbers, or 'reverse'.")
            ),
            "Reordered PDF document"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("reorder_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String rawOrder = context.stringParam("pageOrder", "reverse").toLowerCase();
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_reordered.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);

        int count;
        try (PDDocument src = Loader.loadPDF(input.path().toFile());
             PDDocument dst = new PDDocument()) {
            int total = src.getNumberOfPages();
            List<Integer> order = new ArrayList<>();
            if ("reverse".equals(rawOrder)) {
                for (int i = total; i >= 1; i--) {
                    order.add(i);
                }
            } else {
                for (String token : rawOrder.split(",")) {
                    String trimmed = token.trim();
                    if (trimmed.isEmpty()) continue;
                    int p;
                    try {
                        p = Integer.parseInt(trimmed);
                    } catch (NumberFormatException ex) {
                        throw new BadRequestException("Invalid page number '" + trimmed + "' in pageOrder. Use e.g. '3,1,2' or 'reverse'.");
                    }
                    if (p < 1 || p > total) {
                        throw new BadRequestException("Page " + p + " is out of range (PDF has " + total + " pages).");
                    }
                    order.add(p);
                }
            }
            if (order.isEmpty()) {
                throw new BadRequestException("pageOrder must specify at least 1 valid page.");
            }
            for (int pageNum : order) {
                context.checkCancelled();
                dst.importPage(src.getPage(pageNum - 1));
            }
            dst.save(outPath.toFile());
            count = order.size();
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", count);
        meta.put("pageOrder", rawOrder);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
