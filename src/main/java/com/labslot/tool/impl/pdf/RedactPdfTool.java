package com.labslot.tool.impl.pdf;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

@Component
public class RedactPdfTool implements WorkPilotTool {

    private static final int REDACT_DPI = 150;
    private static final int MAX_PAGES = 50;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "redact_pdf",
            "PDF",
            "Redact PDF",
            "Permanently blacks out matching words/phrases (or percentage boxes) and flattens affected pages to images so hidden text cannot be copied.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("terms", "string", "Words to black out", false, "", "Comma-separated words or phrases (case-insensitive)."),
                    new ToolDescriptor.ParamSpec("regions", "string", "Boxes (optional, p:x,y,w,h %)", false, "", "Optional percentage boxes, e.g. 1:10,20,40,8")
            ),
            "Flattened redacted PDF"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("redact_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        List<String> terms = Arrays.stream(context.stringParam("terms", "").split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .toList();
        Map<Integer, List<float[]>> boxRegions = parseRegions(context.stringParam("regions", ""));

        if (terms.isEmpty() && boxRegions.isEmpty()) {
            throw new BadRequestException("Provide at least one term to redact or a percentage box region");
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_redacted.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int redactionCount = 0;
        int flattenedPages = 0;

        try (PDDocument src = Loader.loadPDF(input.path().toFile());
             PDDocument dst = new PDDocument()) {
            int total = src.getNumberOfPages();
            if (total > MAX_PAGES) {
                throw new BadRequestException("Redaction supports up to " + MAX_PAGES + " pages per PDF on free tier.");
            }
            PDFRenderer renderer = new PDFRenderer(src);
            float scale = REDACT_DPI / 72f;

            for (int i = 0; i < total; i++) {
                context.checkCancelled();
                int pageNum = i + 1;
                List<Rectangle> masks = new ArrayList<>();
                PDRectangle box = src.getPage(i).getMediaBox();

                if (!terms.isEmpty()) {
                    TermLocator locator = new TermLocator(terms, scale);
                    locator.setStartPage(pageNum);
                    locator.setEndPage(pageNum);
                    locator.getText(src);
                    masks.addAll(locator.found);
                }

                List<float[]> pctBoxes = boxRegions.getOrDefault(pageNum, List.of());
                float pagePxW = box.getWidth() * scale;
                float pagePxH = box.getHeight() * scale;
                for (float[] b : pctBoxes) {
                    int rx = Math.round(b[0] / 100f * pagePxW);
                    int ry = Math.round(b[1] / 100f * pagePxH);
                    int rw = Math.round(b[2] / 100f * pagePxW);
                    int rh = Math.round(b[3] / 100f * pagePxH);
                    masks.add(new Rectangle(rx, ry, Math.max(1, rw), Math.max(1, rh)));
                }

                if (masks.isEmpty()) {
                    dst.importPage(src.getPage(i));
                } else {
                    BufferedImage img = renderer.renderImageWithDPI(i, REDACT_DPI, ImageType.RGB);
                    Graphics2D g = img.createGraphics();
                    try {
                        g.setColor(Color.BLACK);
                        for (Rectangle r : masks) {
                            g.fillRect(r.x - 2, r.y - 2, r.width + 4, r.height + 4);
                        }
                    } finally {
                        g.dispose();
                    }
                    PDPage flatPage = new PDPage(new PDRectangle(box.getWidth(), box.getHeight()));
                    dst.addPage(flatPage);
                    PDImageXObject pdImg = LosslessFactory.createFromImage(dst, img);
                    try (PDPageContentStream cs = new PDPageContentStream(dst, flatPage)) {
                        cs.drawImage(pdImg, 0, 0, box.getWidth(), box.getHeight());
                    }
                    redactionCount += masks.size();
                    flattenedPages++;
                }
            }
            dst.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("redactionsApplied", redactionCount);
        meta.put("flattenedPages", flattenedPages);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private Map<Integer, List<float[]>> parseRegions(String raw) {
        Map<Integer, List<float[]>> map = new HashMap<>();
        if (raw == null || raw.isBlank()) return map;
        for (String entry : raw.split(";")) {
            String t = entry.trim();
            if (t.isEmpty()) continue;
            String[] pageAndCoords = t.split(":");
            if (pageAndCoords.length != 2) {
                throw new BadRequestException("Invalid region format '" + t + "'. Use page:x,y,w,h (percentages).");
            }
            int page = Integer.parseInt(pageAndCoords[0].trim());
            String[] nums = pageAndCoords[1].split(",");
            if (nums.length != 4) {
                throw new BadRequestException("Region coordinates must be x,y,w,h percentages");
            }
            float[] rect = new float[4];
            for (int i = 0; i < 4; i++) rect[i] = Float.parseFloat(nums[i].trim());
            map.computeIfAbsent(page, k -> new ArrayList<>()).add(rect);
        }
        return map;
    }

    private static class TermLocator extends PDFTextStripper {
        private final List<String> terms;
        private final float scale;
        private final List<Rectangle> found = new ArrayList<>();

        TermLocator(List<String> terms, float scale) throws IOException {
            this.terms = terms;
            this.scale = scale;
            setSortByPosition(true);
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            if (text == null || positions == null || positions.isEmpty()) return;
            String lower = text.toLowerCase(Locale.ROOT);
            for (String term : terms) {
                int from = 0;
                while ((from = lower.indexOf(term, from)) >= 0) {
                    int end = Math.min(positions.size() - 1, from + term.length() - 1);
                    if (from < positions.size() && end >= from) {
                        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
                        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                        for (int idx = from; idx <= end; idx++) {
                            TextPosition tp = positions.get(idx);
                            minX = Math.min(minX, tp.getXDirAdj());
                            minY = Math.min(minY, tp.getYDirAdj() - tp.getHeightDir());
                            maxX = Math.max(maxX, tp.getXDirAdj() + tp.getWidthDirAdj());
                            maxY = Math.max(maxY, tp.getYDirAdj() + 2f);
                        }
                        found.add(new Rectangle(
                                Math.round(minX * scale),
                                Math.round(minY * scale),
                                Math.max(4, Math.round((maxX - minX) * scale)),
                                Math.max(4, Math.round((maxY - minY) * scale))
                        ));
                    }
                    from += term.length();
                }
            }
        }
    }
}
