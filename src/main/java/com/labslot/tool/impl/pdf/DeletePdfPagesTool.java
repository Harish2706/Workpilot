package com.labslot.tool.impl.pdf;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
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
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
public class DeletePdfPagesTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "delete_pdf_pages",
            "PDF",
            "Delete PDF Pages",
            "Removes specific pages/ranges (e.g. '2-4, 9') and/or automatically drops blank pages from a PDF.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("pages", "string", "Pages to delete (e.g. 2-4, 9)", false, "", "1-indexed pages or ranges to drop."),
                    new ToolDescriptor.ParamSpec("removeBlank", "string", "Remove blank pages? (true/false)", false, "false", "Automatically delete empty/nearly-white pages.")
            ),
            "PDF with selected/blank pages removed"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("delete_pdf_pages requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String pagesSpec = context.stringParam("pages", "");
        boolean removeBlank = Boolean.parseBoolean(context.stringParam("removeBlank", "false"));

        if (pagesSpec.isBlank() && !removeBlank) {
            throw new BadRequestException("Specify pages to delete (e.g. '2, 4-5') or enable removeBlank=true");
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_trimmed.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int originalCount;
        int removedCount = 0;

        try (PDDocument doc = Loader.loadPDF(input.path().toFile())) {
            originalCount = doc.getNumberOfPages();
            Set<Integer> toRemove = new HashSet<>(parsePages(pagesSpec, originalCount));

            if (removeBlank) {
                PDFTextStripper stripper = new PDFTextStripper();
                PDFRenderer renderer = new PDFRenderer(doc);
                for (int p = 1; p <= originalCount; p++) {
                    context.checkCancelled();
                    if (toRemove.contains(p)) continue;
                    stripper.setStartPage(p);
                    stripper.setEndPage(p);
                    String txt = stripper.getText(doc);
                    if (txt != null && !txt.isBlank()) continue;
                    BufferedImage img = renderer.renderImageWithDPI(p - 1, 36, ImageType.GRAY);
                    if (isMostlyWhite(img)) {
                        toRemove.add(p);
                    }
                }
            }

            if (toRemove.size() >= originalCount) {
                throw new BadRequestException("Cannot delete all " + originalCount + " pages from the PDF");
            }

            // Remove highest index first so lower indices remain stable
            List<Integer> desc = toRemove.stream().sorted((a, b) -> Integer.compare(b, a)).toList();
            for (int pageNum : desc) {
                doc.removePage(pageNum - 1);
                removedCount++;
            }
            doc.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("originalPages", originalCount);
        meta.put("removedPages", removedCount);
        meta.put("pageCount", originalCount - removedCount);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private Set<Integer> parsePages(String spec, int totalPages) {
        Set<Integer> result = new HashSet<>();
        if (spec == null || spec.isBlank()) {
            return result;
        }
        for (String token : spec.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.contains("-")) {
                String[] parts = trimmed.split("-", 2);
                int start = Integer.parseInt(parts[0].trim());
                int end = Integer.parseInt(parts[1].trim());
                if (start < 1 || end > totalPages || start > end) {
                    throw new BadRequestException("Invalid page range '" + trimmed + "' for " + totalPages + "-page PDF");
                }
                for (int p = start; p <= end; p++) result.add(p);
            } else {
                int p = Integer.parseInt(trimmed);
                if (p < 1 || p > totalPages) {
                    throw new BadRequestException("Page " + p + " is out of range (1–" + totalPages + ")");
                }
                result.add(p);
            }
        }
        return result;
    }

    private boolean isMostlyWhite(BufferedImage gray) {
        int w = gray.getWidth();
        int h = gray.getHeight();
        long nonWhite = 0;
        long total = (long) w * h;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int lum = gray.getRGB(x, y) & 0xFF;
                if (lum < 245) nonWhite++;
            }
        }
        return total == 0 || ((double) nonWhite / total) < 0.002;
    }
}
