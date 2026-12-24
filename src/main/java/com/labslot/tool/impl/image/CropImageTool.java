package com.labslot.tool.impl.image;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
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
public class CropImageTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "crop_image",
            "IMAGE",
            "Crop Image",
            "Crops an image from the center using 1:1, 4:5, 16:9, or circle mask (transparent PNG).",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("ratio", "string", "Aspect Ratio", false, "1:1", "Choose 1:1, 4:5, 16:9, or circle."),
                    new ToolDescriptor.ParamSpec("circle", "string", "Circle Crop? (true/false)", false, "false", "Set true for a circular avatar PNG.")
            ),
            "Cropped PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("crop_image requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String ratio = context.stringParam("ratio", "1:1").toLowerCase();
        boolean circle = Boolean.parseBoolean(context.stringParam("circle", "false")) || "circle".equals(ratio);

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        double targetAspect = switch (ratio) {
            case "1:1", "circle" -> 1.0;
            case "4:5" -> 4.0 / 5.0;
            case "16:9" -> 16.0 / 9.0;
            default -> (double) src.getWidth() / src.getHeight();
        };

        int srcW = src.getWidth();
        int srcH = src.getHeight();
        int cropW = srcW;
        int cropH = srcH;
        if ((double) srcW / srcH > targetAspect) {
            cropW = Math.max(1, (int) Math.round(srcH * targetAspect));
        } else {
            cropH = Math.max(1, (int) Math.round(srcW / targetAspect));
        }
        int x = (srcW - cropW) / 2;
        int y = (srcH - cropH) / 2;

        boolean outPng = circle || FileTypeDetector.MIME_PNG.equals(input.mimeType());
        BufferedImage out = new BufferedImage(
                cropW,
                cropH,
                outPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (circle) {
                g.setComposite(AlphaComposite.Clear);
                g.fillRect(0, 0, cropW, cropH);
                g.setComposite(AlphaComposite.SrcOver);
                g.setClip(new Ellipse2D.Float(0, 0, cropW, cropH));
            } else if (!outPng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, cropW, cropH);
            }
            g.drawImage(src, 0, 0, cropW, cropH, x, y, x + cropW, y + cropH, null);
        } finally {
            g.dispose();
        }

        String fmt = outPng ? "png" : "jpg";
        String outMime = outPng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_cropped." + fmt,
                "." + fmt
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("width", cropW);
        meta.put("height", cropH);
        meta.put("ratio", ratio);
        meta.put("circle", circle);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
