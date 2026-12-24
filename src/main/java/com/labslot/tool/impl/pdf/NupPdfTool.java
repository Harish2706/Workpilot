package com.labslot.tool.impl.pdf;

import java.awt.Color;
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
import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.util.Matrix;
import org.springframework.stereotype.Component;

@Component
public class NupPdfTool implements WorkPilotTool {

    private static final Set<Integer> ALLOWED = Set.of(2, 4, 6, 9);
    private static final float MARGIN = 18f;
    private static final float GAP = 10f;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "nup_pdf",
            "PDF",
            "N-Up Print Layout",
            "Places 2, 4, 6, or 9 PDF pages per sheet in crisp vector quality for printing handouts and notes.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("pagesPerSheet", "number", "Pages per sheet", false, 4, "Choose 2, 4, 6, or 9.")
            ),
            "Multi-page handout PDF"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("nup_pdf requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        int perSheet = context.intParam("pagesPerSheet", 4);
        if (!ALLOWED.contains(perSheet)) {
            throw new BadRequestException("pagesPerSheet must be 2, 4, 6, or 9");
        }

        int cols = switch (perSheet) {
            case 2 -> 2;
            case 4 -> 2;
            case 6 -> 3;
            default -> 3;
        };
        int rows = perSheet / cols;
        boolean landscape = (perSheet == 2 || perSheet == 6);
        PDRectangle sheetSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_" + perSheet + "up.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);
        int srcPages;
        int outSheets;

        try (PDDocument src = Loader.loadPDF(input.path().toFile());
             PDDocument dst = new PDDocument()) {
            srcPages = src.getNumberOfPages();
            LayerUtility layerUtility = new LayerUtility(dst);

            float cellW = (sheetSize.getWidth() - 2 * MARGIN - (cols - 1) * GAP) / cols;
            float cellH = (sheetSize.getHeight() - 2 * MARGIN - (rows - 1) * GAP) / rows;

            for (int start = 0; start < srcPages; start += perSheet) {
                context.checkCancelled();
                PDPage sheet = new PDPage(sheetSize);
                dst.addPage(sheet);

                try (PDPageContentStream cs = new PDPageContentStream(dst, sheet)) {
                    for (int slot = 0; slot < perSheet && (start + slot) < srcPages; slot++) {
                        int pageIndex = start + slot;
                        int col = slot % cols;
                        int row = slot / cols;
                        float cellX = MARGIN + col * (cellW + GAP);
                        float cellY = sheetSize.getHeight() - MARGIN - (row + 1) * cellH - row * GAP;

                        PDFormXObject form = layerUtility.importPageAsForm(src, pageIndex);
                        PDRectangle srcBox = src.getPage(pageIndex).getMediaBox();
                        float scale = Math.min(cellW / srcBox.getWidth(), cellH / srcBox.getHeight());
                        float drawW = srcBox.getWidth() * scale;
                        float drawH = srcBox.getHeight() * scale;
                        float dx = cellX + (cellW - drawW) / 2f;
                        float dy = cellY + (cellH - drawH) / 2f;

                        cs.saveGraphicsState();
                        cs.setStrokingColor(new Color(200, 200, 200));
                        cs.setLineWidth(0.5f);
                        cs.addRect(cellX, cellY, cellW, cellH);
                        cs.stroke();
                        cs.transform(Matrix.getTranslateInstance(dx, dy));
                        cs.transform(Matrix.getScaleInstance(scale, scale));
                        cs.drawForm(form);
                        cs.restoreGraphicsState();
                    }
                }
            }
            outSheets = dst.getNumberOfPages();
            dst.save(outPath.toFile());
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("originalPages", srcPages);
        meta.put("pagesPerSheet", perSheet);
        meta.put("pageCount", outSheets);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }
}
