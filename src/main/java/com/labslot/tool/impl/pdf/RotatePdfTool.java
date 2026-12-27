package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.springframework.stereotype.Component;

@Component
public class RotatePdfTool implements WorkPilotTool {

    private static final Set<Integer> ALLOWED_ANGLES = Set.of(90, 180, 270);

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "rotate_pdf",
            "PDF",
            "Rotate PDF",
            "Rotates all pages of a PDF clockwise by 90, 180, or 270 degrees.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("degrees", "number", "Degrees (90, 180, 270)", false, 90, "Clockwise rotation angle (use 270 for 90° counter-clockwise)."),
                    new ToolDescriptor.ParamSpec("pages", "string", "Pages (optional, e.g. 'all', '1,3', 'last')", false, "all", "Leave as 'all' to rotate every page.")
            ),
            "Rotated PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("rotate_pdf requires exactly 1 PDF file");
        }
        Object raw = params.get("degrees");
        if (raw != null) {
            try {
                int degrees = raw instanceof Number n ? n.intValue() : Integer.parseInt(raw.toString().trim());
                if (!ALLOWED_ANGLES.contains(degrees)) {
                    throw new BadRequestException("degrees must be 90, 180, or 270");
                }
            } catch (NumberFormatException ex) {
                throw new BadRequestException("degrees must be 90, 180, or 270");
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        int degrees = context.intParam("degrees", 90);
        degrees = ((degrees % 360) + 360) % 360;
        if (!ALLOWED_ANGLES.contains(degrees)) {
            throw new BadRequestException("degrees must be 90, 180, or 270");
        }
        String pagesSpec = context.stringParam("pages", "all");
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_rotated.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);

        int pageCount;
        int rotatedCount = 0;
        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            pageCount = doc.getNumberOfPages();
            Set<Integer> targets = PageRangeResolver.resolve(
                    (pagesSpec == null || pagesSpec.isBlank()) ? "all" : pagesSpec,
                    pageCount
            );
            for (int p : targets) {
                context.checkCancelled();
                PDPage page = doc.getPage(p - 1);
                page.setRotation((page.getRotation() + degrees) % 360);
                rotatedCount++;
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("rotatedPages", rotatedCount);
        meta.put("degrees", degrees);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
