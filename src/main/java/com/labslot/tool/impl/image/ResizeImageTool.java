package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import org.springframework.stereotype.Component;

@Component
public class ResizeImageTool implements WorkPilotTool {

    private static final int MAX_DIMENSION = 8000;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "resize_image",
            "IMAGE",
            "Resize Image",
            "Resizes PNG, JPG, JPEG, or WebP images to target pixel dimensions while preserving aspect ratio by default.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("width", "number", "Target Width (px)", false, 1080, "Max output width in pixels (16–8000)."),
                    new ToolDescriptor.ParamSpec("height", "number", "Target Height (px)", false, "", "Optional height in pixels. Leave blank to auto-scale proportionally.")
            ),
            "Resized PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("resize_image requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        int targetW = context.intParam("width", 0);
        int targetH = context.intParam("height", 0);
        if (targetW <= 0 && targetH <= 0) {
            targetW = Math.min(1080, src.getWidth());
        }
        if (targetW > 0 && targetH <= 0) {
            targetH = Math.max(1, (int) Math.round((double) src.getHeight() * targetW / src.getWidth()));
        } else if (targetH > 0 && targetW <= 0) {
            targetW = Math.max(1, (int) Math.round((double) src.getWidth() * targetH / src.getHeight()));
        }
        if (targetW < 1 || targetH < 1 || targetW > MAX_DIMENSION || targetH > MAX_DIMENSION) {
            throw new BadRequestException("Dimensions must be between 1 and " + MAX_DIMENSION + " px");
        }

        boolean writePng = FileTypeDetector.MIME_PNG.equals(input.mimeType());
        int imageType = writePng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage out = new BufferedImage(targetW, targetH, imageType);
        Graphics2D g = out.createGraphics();
        try {
            if (!writePng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, targetW, targetH);
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }

        String ext = writePng ? ".png" : ".jpg";
        String formatName = writePng ? "png" : "jpg";
        String outMime = writePng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_" + targetW + "x" + targetH + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, formatName, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("originalWidth", src.getWidth());
        meta.put("originalHeight", src.getHeight());
        meta.put("width", targetW);
        meta.put("height", targetH);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
