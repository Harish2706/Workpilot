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
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

@Component
public class CompressPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "compress_pdf",
            "PDF",
            "Optimize PDF (Lossless)",
            "Applies lossless PDFBox object-stream compression without degrading image quality. Reports honestly if a size target requires external lossy downsampling.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("maxSizeBytes", "number", "Target max size (bytes)", false, null, "Optional target file size in bytes."),
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output file name", false, "", "Optional output PDF name.")
            ),
            "Losslessly optimized PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("compress_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        Long maxSizeBytes = context.longParam("maxSizeBytes", null);
        long originalSize = Files.size(input.path());
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_optimized.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);

        int pageCount;
        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            pageCount = doc.getNumberOfPages();
            doc.save(outPath.toFile(), CompressParameters.DEFAULT_COMPRESSION);
        }

        long finalSize = Files.size(outPath);
        List<String> warnings = new ArrayList<>();
        if (finalSize >= originalSize) {
            Files.copy(input.path(), outPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            finalSize = originalSize;
            warnings.add("PDF was already compact; lossless optimization could not shrink it further.");
        }
        boolean targetMet = maxSizeBytes == null || finalSize <= maxSizeBytes;
        if (!targetMet) {
            warnings.add("Output is " + finalSize + " bytes, still above target " + maxSizeBytes
                    + " bytes. Phase 1 uses lossless PDFBox compression only (no silent quality loss).");
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("originalSizeBytes", originalSize);
        meta.put("sizeBytes", finalSize);
        meta.put("savedBytes", Math.max(0, originalSize - finalSize));
        meta.put("targetMet", targetMet);

        return new ToolResult(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta, warnings);
    }
}
