package com.labslot.tool.impl.pdf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentProperties;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.springframework.stereotype.Component;

@Component
public class RemovePdfWatermarkTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "remove_pdf_watermark",
            "PDF",
            "Remove Watermark (Best-Effort)",
            "Safely removes PDF watermark annotations and optional watermark layers (OCGs). Does not modify scanned/rasterized page pixels.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(),
            "PDF with watermark layers/annotations removed"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("remove_pdf_watermark requires 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_nowatermark.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int removedAnnotations = 0;
        int disabledLayers = 0;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            for (PDPage page : doc.getPages()) {
                List<PDAnnotation> keep = new ArrayList<>();
                for (PDAnnotation ann : page.getAnnotations()) {
                    String sub = ann.getSubtype() != null ? ann.getSubtype().toLowerCase(Locale.ROOT) : "";
                    String name = ann.getAnnotationName() != null ? ann.getAnnotationName().toLowerCase(Locale.ROOT) : "";
                    if (sub.contains("watermark") || sub.contains("stamp") || name.contains("watermark")) {
                        removedAnnotations++;
                    } else {
                        keep.add(ann);
                    }
                }
                page.setAnnotations(keep);
            }

            PDOptionalContentProperties ocp = doc.getDocumentCatalog().getOCProperties();
            if (ocp != null) {
                for (PDOptionalContentGroup group : ocp.getOptionalContentGroups()) {
                    String gName = group.getName() != null ? group.getName().toLowerCase(Locale.ROOT) : "";
                    if (gName.contains("watermark") || gName.contains("background") || gName.contains("draft")) {
                        ocp.setGroupEnabled(group, false);
                        disabledLayers++;
                    }
                }
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("removedAnnotations", removedAnnotations);
        meta.put("disabledLayers", disabledLayers);
        meta.put("mode", "best-effort-safe");
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
