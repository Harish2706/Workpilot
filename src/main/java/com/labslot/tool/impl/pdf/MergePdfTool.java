package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

@Component
public class MergePdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "merge_pdf",
            "PDF",
            "Merge PDFs",
            "Combines 2 or more PDF files in order into a single PDF document.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            2,
            10,
            List.of(
                    new ToolDescriptor.ParamSpec(
                            "outputFileName",
                            "string",
                            "Output file name",
                            false,
                            "merged.pdf",
                            "Name of the merged PDF file."
                    )
            ),
            "Single merged PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() < 2) {
            throw new BadRequestException("merge_pdf requires at least 2 PDF files");
        }
        for (ToolInput input : inputs) {
            if (!FileTypeDetector.MIME_PDF.equals(input.mimeType())) {
                throw new BadRequestException("merge_pdf only accepts PDF files, got: " + input.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        String outputName = context.outputNameParam("merged.pdf", ".pdf");
        Path outputPath = context.workDir().resolve(outputName);

        PDFMergerUtility merger = new PDFMergerUtility();
        merger.setDestinationFileName(outputPath.toString());
        for (ToolInput input : context.inputs()) {
            context.checkCancelled();
            merger.addSource(input.path().toFile());
        }
        merger.mergeDocuments(IOUtils.createMemoryOnlyStreamCache());

        int pageCount;
        try (PDDocument merged = Loader.loadPDF(outputPath.toFile())) {
            pageCount = merged.getNumberOfPages();
        }

        long sizeBytes = Files.size(outputPath);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("sourceCount", context.inputs().size());
        meta.put("sizeBytes", sizeBytes);

        return ToolResult.of(
                List.of(new ToolOutput(outputPath, outputName, FileTypeDetector.MIME_PDF, meta)),
                meta
        );
    }
}
