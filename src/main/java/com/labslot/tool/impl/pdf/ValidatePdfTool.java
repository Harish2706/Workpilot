package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

@Component
public class ValidatePdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "validate_pdf",
            "PDF",
            "Validate PDF",
            "Verifies PDF integrity, page count, encryption status, and optional maximum file size.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            10,
            List.of(
                    new ToolDescriptor.ParamSpec(
                            "maxSizeBytes",
                            "number",
                            "Max size (bytes)",
                            false,
                            null,
                            "Optional upper limit for each PDF file size in bytes."
                    )
            ),
            "Validation report with pass/fail status, page counts, and file sizes"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.isEmpty()) {
            throw new BadRequestException("validate_pdf requires at least 1 PDF file");
        }
        for (ToolInput input : inputs) {
            if (!FileTypeDetector.MIME_PDF.equals(input.mimeType())) {
                throw new BadRequestException("validate_pdf only accepts PDF files, got: " + input.fileName());
            }
        }
        Object max = params.get("maxSizeBytes");
        if (max != null) {
            try {
                long value = max instanceof Number n ? n.longValue() : Long.parseLong(max.toString().trim());
                if (value <= 0) {
                    throw new BadRequestException("maxSizeBytes must be positive");
                }
            } catch (NumberFormatException ex) {
                throw new BadRequestException("maxSizeBytes must be a valid integer");
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        Long maxSizeBytes = context.longParam("maxSizeBytes", null);
        List<Map<String, Object>> filesReport = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean allValid = true;

        for (ToolInput input : context.inputs()) {
            context.checkCancelled();
            Path path = input.path();
            long size = Files.size(path);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fileName", input.fileName());
            item.put("sizeBytes", size);
            try (PDDocument doc = Loader.loadPDF(path.toFile())) {
                int pages = doc.getNumberOfPages();
                item.put("valid", true);
                item.put("pageCount", pages);
                item.put("encrypted", doc.isEncrypted());
                if (maxSizeBytes != null) {
                    boolean withinLimit = size <= maxSizeBytes;
                    item.put("withinSizeLimit", withinLimit);
                    item.put("maxSizeBytes", maxSizeBytes);
                    if (!withinLimit) {
                        allValid = false;
                        warnings.add(input.fileName() + " is " + size + " bytes, exceeding target "
                                + maxSizeBytes + " bytes. Lossless PDFBox optimization alone could not meet this limit; "
                                + "consider splitting pages or reducing embedded image resolution externally.");
                    }
                }
            } catch (Exception ex) {
                item.put("valid", false);
                item.put("error", "PDF could not be opened or is corrupted");
                allValid = false;
            }
            filesReport.add(item);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("valid", allValid);
        summary.put("checkedCount", filesReport.size());
        summary.put("files", filesReport);
        return new ToolResult(List.of(), summary, warnings);
    }
}
