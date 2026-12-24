package com.labslot.tool.impl.image;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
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
public class ImageWatermarkTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "image_watermark",
            "IMAGE",
            "Watermark Image",
            "Stamps a clean diagonal semi-transparent text watermark across an image.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("text", "string", "Watermark Text", false, "CONFIDENTIAL", "Short text to stamp across the image.")
            ),
            "Watermarked PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("image_watermark requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String text = context.stringParam("text", "CONFIDENTIAL");
        if (text.length() > 48) text = text.substring(0, 48);

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        int w = src.getWidth();
        int h = src.getHeight();
        boolean outPng = FileTypeDetector.MIME_PNG.equals(input.mimeType());
        BufferedImage out = new BufferedImage(w, h, outPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            if (!outPng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, w, h);
            }
            g.drawImage(src, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.30f));
            int fontSize = Math.max(18, Math.min(96, Math.min(w, h) / 9));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, fontSize));
            g.setColor(Color.DARK_GRAY);
            FontMetrics fm = g.getFontMetrics();
            int tw = fm.stringWidth(text);
            g.translate(w / 2.0, h / 2.0);
            g.rotate(Math.toRadians(-30));
            g.drawString(text, -tw / 2, fm.getAscent() / 3);
        } finally {
            g.dispose();
        }

        String fmt = outPng ? "png" : "jpg";
        String outMime = outPng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_watermarked." + fmt,
                "." + fmt
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("watermarkText", text);
        meta.put("width", w);
        meta.put("height", h);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
