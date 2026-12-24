package com.labslot.tool.impl.pdf;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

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
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.springframework.stereotype.Component;

@Component
public class EmbedSignaturePdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "embed_signature_pdf",
            "PDF",
            "Embed Signature in PDF",
            "Places a transparent signature PNG cleanly onto chosen PDF pages using normalized coordinates (page, xRatio, yRatio, widthRatio, opacity).",
            List.of("pdf", "png"),
            List.of(FileTypeDetector.MIME_PDF, FileTypeDetector.MIME_PNG),
            List.of(FileTypeDetector.MIME_PDF),
            2,
            2,
            List.of(
                    new ToolDescriptor.ParamSpec("pageMode", "string", "Pages", false, "last", "Choose last, all, or custom."),
                    new ToolDescriptor.ParamSpec("pages", "string", "Custom pages (e.g. 1,3)", false, "", "1-indexed pages when pageMode=custom."),
                    new ToolDescriptor.ParamSpec("xRatio", "number", "X Position (0–1)", false, 0.65, "Left edge as fraction of page width."),
                    new ToolDescriptor.ParamSpec("yRatio", "number", "Y Position from top (0–1)", false, 0.80, "Top edge as fraction of page height."),
                    new ToolDescriptor.ParamSpec("widthRatio", "number", "Width Ratio (0.05–0.8)", false, 0.24, "Signature width relative to page width."),
                    new ToolDescriptor.ParamSpec("opacity", "number", "Opacity (0.1–1.0)", false, 1.0, "Signature opacity.")
            ),
            "Signed PDF file"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 2) {
            throw new BadRequestException("embed_signature_pdf requires 1 PDF and 1 PNG signature");
        }
        boolean hasPdf = inputs.stream().anyMatch(i -> FileTypeDetector.MIME_PDF.equals(i.mimeType()));
        boolean hasPng = inputs.stream().anyMatch(i -> FileTypeDetector.MIME_PNG.equals(i.mimeType()));
        if (!hasPdf || !hasPng) {
            throw new BadRequestException("Provide both a PDF document and a PNG signature image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput pdfIn = context.inputs().stream()
                .filter(i -> FileTypeDetector.MIME_PDF.equals(i.mimeType())).findFirst()
                .orElseThrow(() -> new BadRequestException("Missing PDF input"));
        ToolInput sigIn = context.inputs().stream()
                .filter(i -> FileTypeDetector.MIME_PNG.equals(i.mimeType())).findFirst()
                .orElseThrow(() -> new BadRequestException("Missing PNG signature input"));

        BufferedImage sigImg = ImageIO.read(sigIn.path().toFile());
        if (sigImg == null) {
            throw new BadRequestException("Could not decode signature PNG");
        }

        String pageMode = context.stringParam("pageMode", "last").toLowerCase(Locale.ROOT);
        String customPages = context.stringParam("pages", "");
        double xRatio = clamp(doubleParam(context, "xRatio", 0.65), 0.0, 0.95);
        double yRatio = clamp(doubleParam(context, "yRatio", 0.80), 0.0, 0.95);
        double widthRatio = clamp(doubleParam(context, "widthRatio", 0.24), 0.05, 0.85);
        float opacity = (float) clamp(doubleParam(context, "opacity", 1.0), 0.1, 1.0);

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(pdfIn.fileName()) + "_signed.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int stampedPages = 0;

        try (PDDocument doc = Loader.loadPDF(pdfIn.path().toFile())) {
            int total = doc.getNumberOfPages();
            Set<Integer> targets = resolvePages(pageMode, customPages, total);
            PDImageXObject pdSig = LosslessFactory.createFromImage(doc, sigImg);
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(opacity);

            float aspect = (float) sigImg.getHeight() / Math.max(1, sigImg.getWidth());

            for (int p : targets) {
                context.checkCancelled();
                PDPage page = doc.getPage(p - 1);
                PDRectangle box = page.getMediaBox();
                float drawW = (float) (box.getWidth() * widthRatio);
                float drawH = drawW * aspect;
                float drawX = (float) (box.getWidth() * xRatio);
                // Convert top-down UI yRatio into bottom-up PDF coordinates
                float drawY = box.getHeight() - (float) (box.getHeight() * yRatio) - drawH;

                try (PDPageContentStream cs = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setGraphicsStateParameters(gs);
                    cs.drawImage(pdSig, drawX, Math.max(0f, drawY), drawW, drawH);
                }
                stampedPages++;
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("stampedPages", stampedPages);
        meta.put("pageMode", pageMode);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private Set<Integer> resolvePages(String mode, String spec, int total) {
        Set<Integer> set = new HashSet<>();
        if ("all".equals(mode)) {
            for (int i = 1; i <= total; i++) set.add(i);
            return set;
        }
        if ("custom".equals(mode) && !spec.isBlank()) {
            for (String token : spec.split(",")) {
                String t = token.trim();
                if (t.isEmpty()) continue;
                int p = Integer.parseInt(t);
                if (p >= 1 && p <= total) set.add(p);
            }
            if (!set.isEmpty()) return set;
        }
        set.add(total); // default: last page
        return set;
    }

    private double doubleParam(ToolExecutionContext ctx, String key, double fallback) {
        Object val = ctx.params().get(key);
        if (val == null) return fallback;
        if (val instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(val.toString().trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
