package com.labslot.tool.impl.pdf;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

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
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;

@Component
public class CompressPdfTargetTool implements WorkPilotTool {

    private static final int MAX_PAGES_FOR_RASTER = 60;
    private static final int[][] PROFILES = {
            {150, 75},
            {120, 62},
            {100, 50},
            {85, 40},
            {72, 32}
    };

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "compress_pdf_target",
            "PDF",
            "Compress PDF to Size",
            "Compresses a PDF toward an exact KB/MB portal limit (e.g. 200 KB, 500 KB, 1 MB, 2 MB) using safe iterative optimization with a 72 DPI legibility floor.",
            List.of("pdf"),
            List.of(FileTypeDetector.MIME_PDF),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("targetKb", "number", "Target Size (KB)", true, 500, "Desired max PDF size in KB (e.g., 200, 500, 1024)."),
                    new ToolDescriptor.ParamSpec("dpi", "number", "Max Render DPI", false, 0, "Optional DPI override for raster fallback (e.g. 96)."),
                    new ToolDescriptor.ParamSpec("grayscale", "boolean", "Grayscale fallback", false, false, "Convert rasterized pages to grayscale for smaller file size."),
                    new ToolDescriptor.ParamSpec("outputFileName", "string", "Output PDF name", false, "", "Optional output file name.")
            ),
            "Compressed PDF targeting requested KB/MB limit"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.MIME_PDF.equals(inputs.get(0).mimeType())) {
            throw new BadRequestException("compress_pdf_target requires exactly 1 PDF file");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        long originalBytes = Files.size(input.path());
        long targetBytes = resolveTargetBytes(context);

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_target.pdf",
                ".pdf"
        );
        Path outPath = context.workDir().resolve(outName);

        // Step 1: Try lossless save first (preserves sharp vector text!)
        byte[] bestBytes;
        int pageCount;
        try (PDDocument doc = Loader.loadPDF(input.path().toFile());
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            pageCount = doc.getNumberOfPages();
            doc.setAllSecurityToBeRemoved(true);
            doc.save(bos);
            bestBytes = bos.toByteArray();
        }
        String strategy = "lossless";
        int usedDpi = 0;
        int usedQuality = 0;

        // Step 2: If already under target, keep the lossless copy!
        int requestedDpi = context.intParam("dpi", 0);
        boolean grayscale = Boolean.parseBoolean(String.valueOf(context.params().getOrDefault("grayscale", false)));

        if (bestBytes.length > targetBytes && originalBytes <= targetBytes) {
            bestBytes = Files.readAllBytes(input.path());
            strategy = "original-already-under-target";
        } else if (bestBytes.length > targetBytes || requestedDpi > 0 || grayscale) {
            if (pageCount > MAX_PAGES_FOR_RASTER) {
                throw new BadRequestException(
                        "This PDF has " + pageCount + " pages (max " + MAX_PAGES_FOR_RASTER
                                + " for target-size raster compression on free tier). Split it first or use lossless Compress PDF.");
            }
            int[][] profileList = requestedDpi > 0
                    ? new int[][]{{Math.max(72, Math.min(200, requestedDpi)), grayscale ? 45 : 55}, {72, 30}}
                    : PROFILES;
            try (PDDocument src = Loader.loadPDF(input.path().toFile())) {
                PDFRenderer renderer = new PDFRenderer(src);
                for (int[] profile : profileList) {
                    context.checkCancelled();
                    int dpi = profile[0];
                    int quality = profile[1];
                    byte[] candidate = renderCompressed(src, renderer, dpi, quality, grayscale);
                    if (candidate.length < bestBytes.length) {
                        bestBytes = candidate;
                        strategy = grayscale ? "raster-jpeg-grayscale" : "raster-jpeg";
                        usedDpi = dpi;
                        usedQuality = quality;
                    }
                    if (bestBytes.length <= targetBytes) {
                        break;
                    }
                }
            }
        }

        Files.write(outPath, bestBytes);
        boolean achieved = bestBytes.length <= targetBytes;

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("pageCount", pageCount);
        meta.put("originalBytes", originalBytes);
        meta.put("sizeBytes", (long) bestBytes.length);
        meta.put("targetBytes", targetBytes);
        meta.put("targetAchieved", achieved);
        meta.put("strategy", strategy);
        meta.put("grayscale", grayscale);
        if (usedDpi > 0) {
            meta.put("dpi", usedDpi);
            meta.put("jpegQuality", usedQuality);
        }
        if (!achieved) {
            meta.put("note", "Smallest readable copy (72 DPI floor) is " + bestBytes.length
                    + " bytes, still above " + targetBytes + " bytes. Try splitting pages or raising the limit.");
        }
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PDF, meta)), meta);
    }

    private long resolveTargetBytes(ToolExecutionContext context) {
        Long rawBytes = context.longParam("targetBytes", null);
        if (rawBytes != null && rawBytes > 0) {
            return Math.max(10_240L, rawBytes);
        }
        Long maxBytes = context.longParam("maxSizeBytes", null);
        if (maxBytes != null && maxBytes > 0) {
            return Math.max(10_240L, maxBytes);
        }
        int targetKb = context.intParam("targetKb", 500);
        if (targetKb < 10) {
            throw new BadRequestException("targetKb must be at least 10 KB");
        }
        return targetKb * 1024L;
    }

    private byte[] renderCompressed(PDDocument src, PDFRenderer renderer, int dpi, int quality, boolean grayscale) throws Exception {
        try (PDDocument out = new PDDocument(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
            ImageWriter writer = writers.next();
            try {
                ImageType imageType = grayscale ? ImageType.GRAY : ImageType.RGB;
                for (int i = 0; i < src.getNumberOfPages(); i++) {
                    PDRectangle box = src.getPage(i).getMediaBox();
                    BufferedImage img = renderer.renderImageWithDPI(i, dpi, imageType);
                    byte[] jpg = encodeJpeg(writer, img, quality);

                    PDPage page = new PDPage(new PDRectangle(box.getWidth(), box.getHeight()));
                    out.addPage(page);
                    PDImageXObject pdImg = PDImageXObject.createFromByteArray(out, jpg, "p" + i);
                    try (PDPageContentStream cs = new PDPageContentStream(out, page)) {
                        cs.drawImage(pdImg, 0, 0, box.getWidth(), box.getHeight());
                    }
                }
            } finally {
                writer.dispose();
            }
            out.save(bos);
            return bos.toByteArray();
        }
    }

    private byte[] encodeJpeg(ImageWriter writer, BufferedImage img, int quality) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality / 100f);
            writer.write(null, new IIOImage(img, null, null), param);
        }
        return out.toByteArray();
    }
}
