package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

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
import org.springframework.stereotype.Component;

@Component
public class BatchImageProcessTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "batch_image_process",
            "IMAGE",
            "Batch Process Images",
            "Resizes, converts, and compresses 1–20 images in one run and bundles them into a clean ZIP archive.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_ZIP),
            1,
            20,
            List.of(
                    new ToolDescriptor.ParamSpec("width", "number", "Max Width (px)", false, 1080, "Scale down wider images while preserving aspect ratio."),
                    new ToolDescriptor.ParamSpec("format", "string", "Output Format", false, "jpg", "Choose jpg or png."),
                    new ToolDescriptor.ParamSpec("quality", "number", "JPG Quality (10–95)", false, 78, "Compression quality when outputting JPG.")
            ),
            "ZIP archive of processed images"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.isEmpty()) {
            throw new BadRequestException("batch_image_process requires at least 1 image");
        }
        for (ToolInput in : inputs) {
            if (!FileTypeDetector.IMAGE_MIMES.contains(in.mimeType())) {
                throw new BadRequestException("Unsupported image: " + in.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        int maxW = Math.max(16, Math.min(8000, context.intParam("width", 1080)));
        String fmt = context.stringParam("format", "jpg").toLowerCase(Locale.ROOT);
        if ("jpeg".equals(fmt)) fmt = "jpg";
        if (!"jpg".equals(fmt) && !"png".equals(fmt)) {
            throw new BadRequestException("format must be jpg or png");
        }
        int quality = Math.max(10, Math.min(95, context.intParam("quality", 78)));

        String outName = context.outputNameParam("processed_images.zip", ".zip");
        Path outPath = context.workDir().resolve(outName);
        int processed = 0;

        try (OutputStream os = Files.newOutputStream(outPath);
             ZipOutputStream zos = new ZipOutputStream(os)) {
            for (ToolInput in : context.inputs()) {
                context.checkCancelled();
                BufferedImage src = ImageIO.read(in.path().toFile());
                if (src == null) continue;

                int tw = src.getWidth();
                int th = src.getHeight();
                if (tw > maxW) {
                    th = Math.max(1, (int) Math.round((double) th * maxW / tw));
                    tw = maxW;
                }

                boolean isPng = "png".equals(fmt);
                BufferedImage img = new BufferedImage(tw, th, isPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                try {
                    if (!isPng) {
                        g.setColor(Color.WHITE);
                        g.fillRect(0, 0, tw, th);
                    }
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.drawImage(src, 0, 0, tw, th, null);
                } finally {
                    g.dispose();
                }

                byte[] bytes = encode(img, fmt, quality);
                String entryName = FilenameSanitizer.stripExtension(in.fileName()) + "." + fmt;
                zos.putNextEntry(new ZipEntry(entryName));
                zos.write(bytes);
                zos.closeEntry();
                processed++;
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("processedCount", processed);
        meta.put("format", fmt);
        meta.put("maxWidth", maxW);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_ZIP, meta)), meta);
    }

    private byte[] encode(BufferedImage img, String fmt, int quality) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if ("png".equals(fmt)) {
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        }
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality / 100f);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return bos.toByteArray();
    }
}
