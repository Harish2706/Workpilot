package com.labslot.tool.impl.pdf;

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
import org.springframework.stereotype.Component;

@Component
public class InsertPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "insert_pdf",
            "PDF",
            "Insert / Append PDF",
            "Inserts a second PDF right after a chosen page (0 = before page 1, 'first', page N, or 'last').",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            2,
            2,
            List.of(
                    new ToolDescriptor.ParamSpec(
                            "afterPage",
                            "string",
                            "Insert after page (e.g. 'last', 'first', '1', '0')",
                            false,
                            "last",
                            "Position in the first PDF where the second PDF's pages will be inserted."
                    )
            ),
            "Combined PDF with inserted pages at the requested position"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 2) {
            throw new BadRequestException("insert_pdf requires exactly 2 PDF files (base PDF and PDF to insert)");
        }
        for (ToolInput in : inputs) {
            if (!FileTypeDetector.MIME_PDF.equals(in.mimeType())) {
                throw new BadRequestException("insert_pdf only accepts PDF files (got " + in.fileName() + ")");
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput base = context.inputs().get(0);
        ToolInput extra = context.inputs().get(1);
        String afterSpec = context.stringParam("afterPage", "last");

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(base.fileName()) + "_inserted.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int basePages;
        int extraPages;
        int insertAfter;

        try (PDDocument baseDoc = Loader.loadPDF(base.path().toFile());
             PDDocument extraDoc = Loader.loadPDF(extra.path().toFile());
             PDDocument outDoc = new PDDocument()) {
            basePages = baseDoc.getNumberOfPages();
            extraPages = extraDoc.getNumberOfPages();
            insertAfter = PageRangeResolver.resolveInsertAfter(afterSpec, basePages);

            for (int i = 0; i < insertAfter; i++) {
                context.checkCancelled();
                outDoc.importPage(baseDoc.getPage(i));
            }
            for (int i = 0; i < extraPages; i++) {
                context.checkCancelled();
                outDoc.importPage(extraDoc.getPage(i));
            }
            for (int i = insertAfter; i < basePages; i++) {
                context.checkCancelled();
                outDoc.importPage(baseDoc.getPage(i));
            }
            outDoc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", basePages + extraPages);
        meta.put("basePages", basePages);
        meta.put("insertedPages", extraPages);
        meta.put("insertedAfterPage", insertAfter);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
